package ee.lastpagans.recruitsrtscamera.battle;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.entities.HorsemanEntity;
import com.talhanation.recruits.entities.CommanderEntity;
import com.talhanation.recruits.entities.SiegeEngineerEntity;
import com.talhanation.recruits.world.RecruitsGroup;
import com.talhanation.recruits.world.RecruitsGroupsSaveData;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.advisor.AdvisorEvent;
import ee.lastpagans.recruitsrtscamera.animation.CommanderAnimationHints;
import ee.lastpagans.recruitsrtscamera.combat.TacticalCombatManager;
import ee.lastpagans.recruitsrtscamera.formation.FormationRuntime;
import ee.lastpagans.recruitsrtscamera.combat.RTSGroupAttackManager;
import ee.lastpagans.recruitsrtscamera.movement.RTSMovementBoostManager;
import ee.lastpagans.recruitsrtscamera.network.AdvisorEventPacket;
import ee.lastpagans.recruitsrtscamera.network.BattleStateSyncPacket;
import ee.lastpagans.recruitsrtscamera.network.RTSCameraNetwork;
import ee.lastpagans.recruitsrtscamera.persistence.RTSRoutingSavedData;
import ee.lastpagans.recruitsrtscamera.runtime.RecruitRuntimeRegistry;
import ee.lastpagans.recruitsrtscamera.runtime.RecruitSpatialIndex;
import ee.lastpagans.recruitsrtscamera.runtime.ServerThreadGate;
import ee.lastpagans.recruitsrtscamera.server.BodyguardManager;
import ee.lastpagans.recruitsrtscamera.server.MoraleItemRegistry;
import ee.lastpagans.recruitsrtscamera.troops.TroopStatService;
import ee.lastpagans.recruitsrtscamera.troops.RTSModifierIds;
import ee.lastpagans.recruitsrtscamera.config.RTSServerConfig;
import ee.lastpagans.recruitsrtscamera.regiment.Capability;
import ee.lastpagans.recruitsrtscamera.regiment.CapabilityMath;
import ee.lastpagans.recruitsrtscamera.regiment.CapabilityValue;
import ee.lastpagans.recruitsrtscamera.regiment.ChargeSession;
import ee.lastpagans.recruitsrtscamera.regiment.CohesionMath;
import ee.lastpagans.recruitsrtscamera.regiment.Encumbrance;
import ee.lastpagans.recruitsrtscamera.regiment.MoraleMath;
import ee.lastpagans.recruitsrtscamera.regiment.MoraleShockService;
import ee.lastpagans.recruitsrtscamera.regiment.ExhaustionStages;
import ee.lastpagans.recruitsrtscamera.regiment.InspectionPolicy;
import ee.lastpagans.recruitsrtscamera.regiment.RegimentOrders;
import ee.lastpagans.recruitsrtscamera.runtime.RecruitRuntimeBrain;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Battlefield conditions for every loaded regiment, sampled every {@value #SAMPLE_INTERVAL} ticks
 * on the server thread.
 *
 * <p>Single owner of: exhaustion (per soldier, persisted, modified by Endurance), cohesion (per
 * regiment, derived from real positions), morale shocks (one ledger per regiment, scaled by
 * Resolve, applied to native Recruit morale, which remains the per-soldier truth), morale state
 * with hysteresis, rout contagion (local only), combat sessions and the regiment snapshot sent
 * to owners. Charge sessions are advanced from here but owned by {@link ChargeManager}; training
 * by {@link OfficerService}.</p>
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BattleMechanicsManager {
    public static final String FATIGUE_KEY = "RecruitsRTSCameraFatigue";
    private static final String FATIGUE_STAGE_KEY = "RecruitsRTSCameraFatigueStage";
    private static final UUID FATIGUE_SPEED_ID = RTSModifierIds.EXHAUSTION_SPEED;

    private static final int SAMPLE_INTERVAL = 5;
    private static final int COMBAT_SESSION_TIMEOUT = 20 * 25;
    public static final double STANDARD_GUARD_RADIUS = 10.0D;
    private static final int STANDARD_GUARD_COUNT = 4;
    private static final double BODYGUARD_GUARD_RADIUS = 12.0D;
    private static final int BODYGUARD_GUARD_COUNT = 6;
    /** Raw (pre-Resolve) shock magnitudes. Provisional; see docs/REGIMENT_SYSTEM.md. */
    private static final double STANDARD_FALLEN_SHOCK = 10.0D;
    private static final double OFFICER_DEATH_SHOCK = 22.0D;
    private static final double GENERAL_DEATH_SHOCK = 24.0D;
    private static final double FATIGUE_GAIN_SCALE = 1.0D / 2.3D;
    public static final double COMMANDER_AURA_RADIUS = 28.0D;
    private static final float COMMANDER_AURA_RECOVERY_PER_SAMPLE = 0.10F;
    private static final double DEFAULT_SPACING = 1.4D;

    private static final Map<UUID, Vec3> LAST_POSITIONS = new ConcurrentHashMap<>();
    private static final Map<UUID, CombatState> COMBAT = new ConcurrentHashMap<>();
    private static final Map<UUID, RegimentState> REGIMENTS = new ConcurrentHashMap<>();
    private static final Map<String, Long> ADVISOR_COOLDOWNS = new ConcurrentHashMap<>();
    /** Dispatch (any thread) is separate from execution (server thread); see MoraleShockService. */
    private static final MoraleShockService SHOCKS = new MoraleShockService(work -> ServerThreadGate.defer(null, work));
    private static int tickCounter;

    private BattleMechanicsManager() {
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            BodyguardManager.tick(player);
        }

        if (++tickCounter % SAMPLE_INTERVAL != 0) return;
        long now = server.overworld().getGameTime();
        Map<UUID, GroupRuntime> runtime = collectAndUpdateFatigue(server);
        updateCohesionAndCharges(runtime, now);
        updateCombatStates(server, runtime, now);
        List<OfficerService.Regiment> regiments = new ArrayList<>();
        for (GroupRuntime group : runtime.values()) {
            CombatState combat = COMBAT.get(group.groupId);
            regiments.add(new OfficerService.Regiment(group.groupId, group.ownerId, group.level, group.members,
                    combat != null && now - combat.lastCombatTick <= COMBAT_SESSION_TIMEOUT,
                    RoutedGroupManager.isGroupRouting(group.groupId), group.averageExhaustion()));
        }
        OfficerService.onSample(regiments, now);
        ChargeManager.retain(runtime.keySet(), now);
        REGIMENTS.keySet().removeIf(id -> !runtime.containsKey(id) && !RoutedGroupManager.isGroupRouting(id)
                && !COMBAT.containsKey(id));
        SHOCKS.retain(REGIMENTS.keySet());
        if (tickCounter % 20 == 0) {
            syncPlayers(server, runtime);
        }
    }

    @SubscribeEvent
    public static void onHurt(LivingHurtEvent event) {
        if (event.getEntity().level().isClientSide) return;
        LivingEntity victim = event.getEntity();
        Entity rawAttacker = event.getSource().getEntity();
        LivingEntity attacker = rawAttacker instanceof LivingEntity living ? living : null;
        float amount = event.getAmount();
        // Combat-session bookkeeping and guard rallies touch shared maps and other entities:
        // server thread only. A worker-thread hurt event is replayed at the next drain.
        ServerThreadGate.defer(victim.level(), () -> handleHurt(victim, attacker, amount));
    }

    private static void handleHurt(LivingEntity victim, LivingEntity attacker, float amount) {
        long now = victim.level().getGameTime();

        if (victim instanceof ServerPlayer player) {
            if ((BodyguardManager.isRtsActive(player) || BodyguardManager.getBodyguard(player) != null)
                    && amount > 0.0F) {
                notifyAdvisor(player, AdvisorEvent.GENERAL_ATTACKED, 20 * 9, now);
                if (attacker != null && !player.isAlliedTo(attacker)) {
                    rallyBodyguardGuard(player, attacker);
                }
            }
            return;
        }

        if (!(victim instanceof AbstractRecruitEntity recruit) || recruit.getOwnerUUID() == null) return;
        UUID groupId = recruit.getGroup();
        if (groupId == null) return;
        touchCombat((ServerLevel) recruit.level(), recruit, now);

        ServerPlayer owner = recruit.level().getServer().getPlayerList().getPlayer(recruit.getOwnerUUID());
        if (recruit instanceof SiegeEngineerEntity && owner != null) {
            notifyAdvisor(owner, AdvisorEvent.ARTILLERY_ATTACKED, 20 * 10, now);
        }

        if (attacker != null && !recruit.isAlliedTo(attacker)) {
            if (isMoraleBearer(recruit)) {
                rallyStandardGuard((ServerLevel) recruit.level(), recruit, attacker);
            }
        }
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide) return;
        LivingEntity dead = event.getEntity();
        ServerThreadGate.defer(dead.level(), () -> handleDeath(dead));
    }

    private static void handleDeath(LivingEntity dead) {
        if (dead instanceof AbstractRecruitEntity recruit) {
            if (recruit.getGroup() != null && carriesMoraleItem(recruit)
                    && recruit.level() instanceof ServerLevel level) {
                // Losing the sacred/important standard is intentionally a one-time shock, not
                // a permanent aura penalty. The ordinary 20% resistance disappears naturally
                // because the dead bearer no longer counts as a living morale-item carrier.
                applyShock(level, recruit.getGroup(), "standard:" + recruit.getUUID(), STANDARD_FALLEN_SHOCK);
            }
            if (recruit instanceof CommanderEntity && recruit.getGroup() != null
                    && recruit.level() instanceof ServerLevel level) {
                applyShock(level, recruit.getGroup(), "officer:" + recruit.getUUID(), OFFICER_DEATH_SHOCK);
                ServerPlayer owner = recruit.getOwnerUUID() == null ? null
                        : level.getServer().getPlayerList().getPlayer(recruit.getOwnerUUID());
                if (owner != null) {
                    owner.displayClientMessage(Component.literal("[" + recruit.getName().getString()
                            + "] has fallen!"), true);
                }
            }
            return;
        }

        if (!(dead instanceof ServerPlayer player)) return;
        if (!BodyguardManager.isRtsActive(player) && BodyguardManager.getBodyguard(player) == null) return;
        ServerLevel level = player.serverLevel();
        Set<UUID> shockedGroups = new HashSet<>();
        for (AbstractRecruitEntity recruit : RecruitRuntimeRegistry.loaded(level)) {
            if (recruit.isAlive()
                    && player.getUUID().equals(recruit.getOwnerUUID()) && recruit.getGroup() != null) {
                shockedGroups.add(recruit.getGroup());
            }
        }
        for (UUID groupId : shockedGroups) {
            applyShock(level, groupId, "general:" + player.getUUID(), GENERAL_DEATH_SHOCK);
        }
        BodyguardManager.setRtsActive(player, false);
    }

    private static Map<UUID, GroupRuntime> collectAndUpdateFatigue(MinecraftServer server) {
        Map<UUID, GroupRuntime> groups = new HashMap<>();
        for (ServerLevel level : server.getAllLevels()) {
            for (AbstractRecruitEntity recruit : RecruitRuntimeRegistry.loaded(level)) {
                if (!recruit.isAlive()
                        || recruit.getGroup() == null || recruit.getOwnerUUID() == null || RoutedGroupManager.isRouting(recruit)) {
                    continue;
                }
                TroopStatService.SoldierStats statistics = updateFatigue(recruit);
                GroupRuntime group = groups.computeIfAbsent(recruit.getGroup(), id -> new GroupRuntime(
                        id, recruit.getOwnerUUID(), level
                ));
                group.add(recruit, statistics);
            }
        }
        for (GroupRuntime group : groups.values()) {
            FormationRuntime.repairGroundSlots(group.level, group.groupId, group.members);
            TroopStatService.updateGroupLoad(group.groupId, group.totalWeight, group.totalCapacity,
                    group.members.size());
        }
        TroopStatService.retainGroupLoads(groups.keySet());
        return groups;
    }

    /** The single exhaustion system. Endurance changes how fast it builds and recovers. */
    private static TroopStatService.SoldierStats updateFatigue(AbstractRecruitEntity recruit) {
        Vec3 current = recruit.position();
        Vec3 previous = LAST_POSITIONS.put(recruit.getUUID(), current);
        double moved = previous == null ? 0.0D : Math.hypot(current.x - previous.x, current.z - previous.z);
        UUID groupId = recruit.getGroup();
        boolean hasty = groupId != null && RTSMovementBoostManager.isHastyActive(groupId);
        boolean slow = groupId != null && RTSMovementBoostManager.isSlowMarchActive(groupId);
        boolean inMelee = recruit.getTarget() != null && recruit.distanceTo(recruit.getTarget()) < 4.5F;

        double oldFatigue = recruit.getPersistentData().getDouble(FATIGUE_KEY);
        TroopStatService.SoldierStats load = TroopStatService.sample(recruit, oldFatigue);
        double endurance = load.value(Capability.ENDURANCE);
        double gain = SAMPLE_INTERVAL * FATIGUE_GAIN_SCALE * load.fatigueGainMultiplier()
                * CapabilityMath.exhaustionGainFactor(endurance);
        double fatigue = oldFatigue;
        if (hasty && moved > 0.035D) {
            fatigue += 0.12D * gain;
        } else if (inMelee) {
            fatigue += 0.07D * gain;
        } else if (moved > 0.075D && !slow) {
            fatigue += 0.020D * gain;
        } else if (moved > 0.035D) {
            fatigue += 0.004D * gain;
        } else {
            fatigue -= 0.100D * SAMPLE_INTERVAL * load.fatigueRecoveryMultiplier()
                    * CapabilityMath.exhaustionRecoveryFactor(endurance);
        }
        if (recruit instanceof HorsemanEntity) {
            fatigue = oldFatigue + (fatigue - oldFatigue) * 0.70D;
        }
        return storeFatigue(recruit, fatigue);
    }

    private static TroopStatService.SoldierStats storeFatigue(AbstractRecruitEntity recruit, double value) {
        double fatigue = Math.max(0.0D, Math.min(100.0D, Double.isFinite(value) ? value : 0.0D));
        recruit.getPersistentData().putDouble(FATIGUE_KEY, fatigue);
        int stage = fatigueStage(fatigue);
        if (stage != recruit.getPersistentData().getInt(FATIGUE_STAGE_KEY)) {
            recruit.getPersistentData().putInt(FATIGUE_STAGE_KEY, stage);
        }
        applyFatigueModifiers(recruit, stage);
        if (isMoraleBearer(recruit)) {
            CommanderAnimationHints.offer(recruit, CommanderAnimationHints.Hint.STANDARD_BEARER, SAMPLE_INTERVAL + 4);
        }
        if (stage >= 3) {
            CommanderAnimationHints.offer(recruit, CommanderAnimationHints.Hint.EXHAUSTED, SAMPLE_INTERVAL + 4);
        } else if (stage == 2) {
            CommanderAnimationHints.offer(recruit, CommanderAnimationHints.Hint.TIRED, SAMPLE_INTERVAL + 4);
        } else if (stage == 1) {
            CommanderAnimationHints.offer(recruit, CommanderAnimationHints.Hint.WINDED, SAMPLE_INTERVAL + 4);
        }
        return TroopStatService.updateFatigue(recruit, fatigue);
    }

    /**
     * Exhaustion slows soldiers once (movement modifier). Its combat effect is carried only by
     * the condition contribution to Melee Skill, Melee Defence, Missile Skill and Charge Bonus;
     * the former extra attack-damage penalty is gone.
     */
    private static void applyFatigueModifiers(AbstractRecruitEntity recruit, int stage) {
        double speedPenalty = switch (stage) {
            case 1 -> -0.04D;
            case 2 -> -0.09D;
            case 3 -> -0.16D;
            default -> 0.0D;
        };
        AttributeInstance attribute = recruit.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attribute == null) return;
        AttributeModifier existing = attribute.getModifier(FATIGUE_SPEED_ID);
        if (existing != null && Math.abs(existing.getAmount() - speedPenalty) <= 1.0E-6D
                && existing.getOperation() == AttributeModifier.Operation.MULTIPLY_TOTAL) return;
        if (existing != null) attribute.removeModifier(FATIGUE_SPEED_ID);
        if (Math.abs(speedPenalty) > 1.0E-6D) {
            attribute.addTransientModifier(new AttributeModifier(FATIGUE_SPEED_ID, "RTS exhaustion movement",
                    speedPenalty, AttributeModifier.Operation.MULTIPLY_TOTAL));
        }
    }

    private static int fatigueStage(double fatigue) {
        return ExhaustionStages.stage(fatigue);
    }

    /** Charge consequences and similar events: add exhaustion to one soldier (server thread). */
    public static void addExhaustion(AbstractRecruitEntity recruit, double amount) {
        if (recruit == null || !(amount > 0.0D)) return;
        ServerThreadGate.defer(recruit.level(), () -> {
            if (!recruit.isAlive()) return;
            double endurance = TroopStatService.capability(recruit, Capability.ENDURANCE);
            storeFatigue(recruit, recruit.getPersistentData().getDouble(FATIGUE_KEY)
                    + amount * CapabilityMath.exhaustionGainFactor(endurance));
        });
    }

    // --- cohesion ---------------------------------------------------------------------------

    private static void updateCohesionAndCharges(Map<UUID, GroupRuntime> runtime, long now) {
        double seconds = SAMPLE_INTERVAL / 20.0D;
        for (GroupRuntime group : runtime.values()) {
            RegimentState state = REGIMENTS.computeIfAbsent(group.groupId, id -> new RegimentState());
            state.resolve = group.average(Capability.RESOLVE);
            state.discipline = group.average(Capability.DISCIPLINE);
            int n = group.members.size();
            double[] x = new double[n], z = new double[n], sx = new double[n], sz = new double[n];
            boolean slots = true;
            boolean moving = false;
            boolean fighting = false;
            for (int i = 0; i < n; i++) {
                AbstractRecruitEntity member = group.members.get(i);
                Entity body = member.getVehicle() != null ? member.getVehicle() : member;
                x[i] = body.getX();
                z[i] = body.getZ();
                RecruitRuntimeBrain brain = RecruitRuntimeRegistry.brain(member);
                Vec3 slot = brain.authority() == RecruitRuntimeBrain.MovementAuthority.RTS_FORMATION ? brain.desiredSlot() : null;
                if (slot == null) slots = false;
                else { sx[i] = slot.x; sz[i] = slot.z; }
                Vec3 velocity = brain.desiredVelocity();
                if (velocity != null && velocity.horizontalDistanceSqr() > 0.0025D) moving = true;
                if (member.getTarget() != null && member.distanceToSqr(member.getTarget()) < 36.0D) fighting = true;
            }
            CohesionMath.Activity activity = ChargeManager.isCharging(group.groupId) ? CohesionMath.Activity.CHARGING
                    : fighting ? CohesionMath.Activity.ENGAGED
                    : moving ? CohesionMath.Activity.MARCHING : CohesionMath.Activity.HOLDING;
            CohesionMath.MemberGeometry geometry = new CohesionMath.MemberGeometry();
            CohesionMath.Sample sample = CohesionMath.sample(x, z, slots ? sx : null, slots ? sz : null,
                    DEFAULT_SPACING, activity, geometry);
            UUID[] ids = new UUID[n];
            for (int i = 0; i < n; i++) ids[i] = group.members.get(i).getUUID();
            // Retained only for the read-only inspection overlay; nothing reads it for AI.
            state.members = new MemberCohesion(ids, geometry.deviation, geometry.isolated, geometry.tolerance, slots, now);
            double previous = state.cohesion;
            state.cohesion = CohesionMath.smooth(previous, sample.raw(), seconds, state.discipline);
            boolean shocked = now - SHOCKS.lastShockTick(group.groupId) < 60L;
            state.reasons = CohesionMath.reasons(previous, state.cohesion, sample, shocked);
            ChargeManager.sample(group.level, group.groupId, group.members, state.cohesion,
                    group.averageExhaustion(), group.average(Capability.MOBILITY), SAMPLE_INTERVAL);
        }
    }

    /** Current cohesion (0..1) of a regiment; 1 when it has not been sampled. Any thread. */
    public static double cohesion(UUID groupId) {
        RegimentState state = groupId == null ? null : REGIMENTS.get(groupId);
        return state == null ? 1.0D : state.cohesion;
    }

    /** Immediate cohesion loss from a discrete event (failed charge, charge received). */
    public static void disruptCohesion(UUID groupId, double amount) {
        if (groupId == null || !(amount > 0.0D)) return;
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        ServerThreadGate.defer(server.overworld(), () -> {
            RegimentState state = REGIMENTS.computeIfAbsent(groupId, id -> new RegimentState());
            state.cohesion = CohesionMath.disrupt(state.cohesion, amount, state.discipline);
        });
    }

    // --- morale -----------------------------------------------------------------------------

    /**
     * The one entry point for negative morale events. Every shock is keyed: the same key inside
     * the ledger window is applied once, and a burst of shocks is damped (soft cap). The
     * regiment's average Resolve then scales it, a carried standard absorbs 20%, and the result
     * is written to each member's native morale. Safe to call from any thread.
     *
     * @param rawShock positive morale points before Resolve
     */
    public static void applyShock(ServerLevel level, UUID groupId, String key, double rawShock) {
        if (level == null) return;
        SHOCKS.submit(new LevelShockEnvironment(level), groupId, key, rawShock);
    }

    /** Server-thread view of one level for the shock service's execution step. */
    private record LevelShockEnvironment(ServerLevel level) implements MoraleShockService.Environment {
        @Override public long now() { return level.getGameTime(); }

        @Override public double resolve(UUID groupId) {
            RegimentState state = REGIMENTS.get(groupId);
            return state == null ? 35.0D : state.resolve;
        }

        @Override public boolean standardPresent(UUID groupId) { return groupHasMoraleItem(level, groupId); }

        @Override public void applyMorale(UUID groupId, double delta) { writeMorale(level, groupId, (float) delta); }
    }

    private static void writeMorale(ServerLevel level, UUID groupId, float delta) {
        for (AbstractRecruitEntity recruit : RecruitSpatialIndex.group(level, groupId)) {
            if (recruit.isAlive() && groupId.equals(recruit.getGroup())) {
                recruit.setMoral(Math.max(0.0F, Math.min(100.0F, recruit.getMorale() + delta)));
            }
        }
    }

    private static void updateCombatStates(MinecraftServer server, Map<UUID, GroupRuntime> runtime, long now) {
        Set<UUID> seen = new HashSet<>();
        for (GroupRuntime group : runtime.values()) {
            seen.add(group.groupId);
            int persistentCount = persistentGroupSize(group.level, group.groupId, group.members.size());
            boolean fighting = group.members.stream().anyMatch(r -> r.getTarget() != null);
            CombatState state = COMBAT.get(group.groupId);
            if (fighting) {
                if (state == null || now - state.lastCombatTick > COMBAT_SESSION_TIMEOUT) {
                    endSession(group.level, group.groupId, state);
                    state = new CombatState(group.ownerId, Math.max(1, persistentCount), persistentCount, now);
                    COMBAT.put(group.groupId, state);
                }
                state.lastCombatTick = now;
            }
            if (state == null) {
                applyMoraleState(group, averageMorale(group.members), null, now);
                continue;
            }

            if (persistentCount < state.lastCount) {
                int losses = state.lastCount - persistentCount;
                applyShock(group.level, group.groupId, "casualties:" + state.started + ":" + persistentCount,
                        MoraleMath.casualtyShock(losses, state.baseline));
                state.lastCount = persistentCount;
                state.lastCombatTick = now;
            } else if (persistentCount > state.lastCount) {
                // Reinforcements may join the group, but never rewrite the combat baseline.
                state.lastCount = persistentCount;
            }

            applyCommanderAura(server, group);
            int moraleState = applyMoraleState(group, averageMorale(group.members), state, now);
            state.moraleState = moraleState;
            if (moraleState == MoraleMath.State.ROUTED.wire) {
                state.lastCombatTick = now;
            }

            float fatigue = group.averageExhaustion();
            if (fatigue >= ExhaustionStages.EXHAUSTED && !state.exhaustedWarned) {
                state.exhaustedWarned = true;
                notifyAdvisor(server.getPlayerList().getPlayer(group.ownerId), AdvisorEvent.UNITS_EXHAUSTED, 20 * 14, now);
            } else if (fatigue >= ExhaustionStages.TIRED && !state.tiredWarned) {
                state.tiredWarned = true;
                notifyAdvisor(server.getPlayerList().getPlayer(group.ownerId), AdvisorEvent.UNITS_TIRED, 20 * 12, now);
            }

            if (!fighting && state.moraleState != MoraleMath.State.ROUTED.wire
                    && now - state.lastCombatTick > COMBAT_SESSION_TIMEOUT) {
                endSession(group.level, group.groupId, state);
                COMBAT.remove(group.groupId, state);
            }
        }

        for (Map.Entry<UUID, CombatState> entry : List.copyOf(COMBAT.entrySet())) {
            if (seen.contains(entry.getKey())) continue;
            CombatState state = entry.getValue();
            if (!state.routedThisBattle && state.lastCount > 0 && now - state.lastCombatTick <= COMBAT_SESSION_TIMEOUT) {
                notifyAdvisor(server.getPlayerList().getPlayer(state.ownerId), AdvisorEvent.UNIT_FALLEN, 20 * 8, now);
            }
            if (now - state.lastCombatTick > COMBAT_SESSION_TIMEOUT || !RoutedGroupManager.isGroupRouting(entry.getKey())) {
                COMBAT.remove(entry.getKey(), state);
            }
        }
    }

    private static void endSession(ServerLevel level, UUID groupId, CombatState state) {
        if (state == null || state.routedThisBattle) return;
        OfficerService.onBattleEnded(level, groupId, state.ownerId, state.started, state.baseline);
    }

    private static int applyMoraleState(GroupRuntime group, float morale, CombatState combat, long now) {
        RegimentState regiment = REGIMENTS.computeIfAbsent(group.groupId, id -> new RegimentState());
        boolean rangedInMelee = archerMajorityInMelee(group);
        MoraleMath.State next = MoraleMath.next(regiment.moraleState, morale, rangedInMelee);
        boolean alreadyRouting = RoutedGroupManager.isGroupRouting(group.groupId);
        boolean voluntary = alreadyRouting && RoutedGroupManager.isVoluntary(group.groupId);
        if (next == MoraleMath.State.ROUTED || (alreadyRouting && !voluntary)) {
            if (combat == null) {
                combat = new CombatState(group.ownerId, group.members.size(), group.members.size(), now);
                COMBAT.put(group.groupId, combat);
            }
            boolean firstRout = !combat.routedThisBattle;
            combat.moraleState = MoraleMath.State.ROUTED.wire;
            combat.routedThisBattle = true;
            combat.lastCombatTick = now;
            regiment.moraleState = MoraleMath.State.ROUTED;
            if (!combat.routAdvisorTriggered) {
                combat.routAdvisorTriggered = true;
                notifyAdvisor(group.level.getServer().getPlayerList().getPlayer(group.ownerId),
                        AdvisorEvent.UNIT_ROUT, 20 * 7, now);
            }
            RoutedGroupManager.begin(group.level, group.groupId, group.ownerId, group.members, false);
            if (firstRout) spreadRout(group, now);
            return MoraleMath.State.ROUTED.wire;
        }
        regiment.moraleState = next;
        if (next == MoraleMath.State.WAVERING) {
            for (AbstractRecruitEntity recruit : group.members) {
                CommanderAnimationHints.offer(recruit, CommanderAnimationHints.Hint.WAVERING, SAMPLE_INTERVAL + 8);
            }
        }
        return next.wire;
    }

    /** Local contagion: only friendly regiments within 40 blocks, scaled by their situation. */
    private static void spreadRout(GroupRuntime routed, long now) {
        double scale = RTSServerConfig.ROUT_CONTAGION_SCALE.get();
        if (scale <= 0.0D || routed.members.isEmpty()) return;
        Vec3 centre = routed.centre();
        Set<UUID> neighbours = new HashSet<>();
        for (AbstractRecruitEntity nearby : RecruitSpatialIndex.nearby(routed.level, centre, MoraleMath.CONTAGION_RADIUS)) {
            UUID group = nearby.getGroup();
            if (group != null && !group.equals(routed.groupId) && routed.ownerId.equals(nearby.getOwnerUUID())
                    && !RoutedGroupManager.isRouting(nearby)) neighbours.add(group);
        }
        for (UUID neighbour : neighbours) {
            List<AbstractRecruitEntity> members = RecruitSpatialIndex.group(routed.level, neighbour);
            if (members.isEmpty()) continue;
            Vec3 other = centre(members);
            boolean pressured = members.stream().anyMatch(m -> m.getTarget() != null && m.distanceToSqr(m.getTarget()) < 36.0D);
            boolean supported = OfficerService.officer(routed.level, neighbour, routed.ownerId) != null
                    || groupHasMoraleItem(routed.level, neighbour);
            double shock = MoraleMath.contagion(other.distanceTo(centre), pressured, supported, cohesion(neighbour)) * scale;
            applyShock(routed.level, neighbour, "contagion:" + routed.groupId, shock);
        }
    }

    private static boolean archerMajorityInMelee(GroupRuntime group) {
        if (group == null || group.members.isEmpty()) return false;
        int alive = 0;
        int vulnerableArchers = 0;
        for (AbstractRecruitEntity recruit : group.members) {
            if (recruit == null || !recruit.isAlive()) continue;
            alive++;
            LivingEntity target = recruit.getTarget();
            if (target != null && target.isAlive() && recruit.distanceTo(target) < 4.5F
                    && TacticalCombatManager.ranged(recruit)) vulnerableArchers++;
        }
        return alive > 0 && vulnerableArchers * 2 >= alive;
    }

    private static void applyCommanderAura(MinecraftServer server, GroupRuntime group) {
        if (server == null || group == null || group.members.isEmpty()) return;
        ServerPlayer owner = server.getPlayerList().getPlayer(group.ownerId);
        if (owner == null || !owner.isAlive() || owner.level() != group.level) return;
        double radiusSq = COMMANDER_AURA_RADIUS * COMMANDER_AURA_RADIUS;
        List<AbstractRecruitEntity> formationCommanders = group.members.stream()
                .filter(CommanderEntity.class::isInstance).toList();
        List<AbstractRecruitEntity> standards = group.members.stream()
                .filter(BattleMechanicsManager::carriesMoraleItem).toList();
        for (AbstractRecruitEntity recruit : group.members) {
            if (recruit == null || !recruit.isAlive()) continue;
            float recovery = recruit.distanceToSqr(owner) <= radiusSq
                    ? COMMANDER_AURA_RECOVERY_PER_SAMPLE : 0.0F;
            for (AbstractRecruitEntity commander : formationCommanders) {
                if (commander != recruit && commander.distanceToSqr(recruit) <= radiusSq) {
                    // An officer physically embedded in the group is a stronger, local
                    // influence than the remote player-general aura.
                    recovery = Math.max(recovery, 0.24F);
                    break;
                }
            }
            double standardRadiusSq = STANDARD_GUARD_RADIUS * STANDARD_GUARD_RADIUS;
            for (AbstractRecruitEntity bearer : standards) {
                if (bearer.distanceToSqr(recruit) <= standardRadiusSq) {
                    recovery = Math.max(recovery, 0.12F);
                    break;
                }
            }
            if (recovery > 0.0F && recruit.getMorale() < 100.0F) {
                recruit.setMoral(Math.min(100.0F, recruit.getMorale() + recovery));
            }
        }
    }

    /** Current routing state used by the server command gate. */
    public static boolean isGroupRouting(UUID groupId) {
        if (groupId == null) return false;
        CombatState state = COMBAT.get(groupId);
        return RoutedGroupManager.isGroupRouting(groupId)
                || (state != null && state.routedThisBattle && state.moraleState == MoraleMath.State.ROUTED.wire);
    }

    /**
     * Battle-session memory: true once this exact persistent group UUID has routed at least
     * once in its current combat session. It resets only when that session expires.
     */
    public static boolean hasRoutedThisBattle(UUID groupId) {
        if (groupId == null) return false;
        CombatState state = COMBAT.get(groupId);
        return state != null && state.routedThisBattle;
    }

    /** Survivors finished their rally line: command returns (as Hold) with steadied morale. */
    public static void onGroupRallied(ServerLevel level, UUID groupId,
                                      List<AbstractRecruitEntity> members) {
        if (groupId == null || members == null || members.isEmpty()) return;
        CombatState state = COMBAT.get(groupId);
        if (state != null) {
            // routedThisBattle remains latched for the battle-session record; command and live
            // state are restored.
            state.moraleState = MoraleMath.State.STEADY.wire;
            state.lastCombatTick = level == null ? 0L : level.getGameTime();
            state.lastCount = members.size();
        }
        RegimentState regiment = REGIMENTS.get(groupId);
        if (regiment != null) regiment.moraleState = MoraleMath.State.STEADY;
        for (AbstractRecruitEntity recruit : members) {
            recruit.setMoral(Math.max(36.0F, recruit.getMorale()));
        }
    }

    // --- snapshot ---------------------------------------------------------------------------

    private static void syncPlayers(MinecraftServer server, Map<UUID, GroupRuntime> runtime) {
        Map<UUID, Map<UUID, GroupBattleSnapshot>> byOwner = new HashMap<>();
        long now = server.overworld().getGameTime();
        for (GroupRuntime group : runtime.values()) {
            byOwner.computeIfAbsent(group.ownerId, ignored -> new HashMap<>())
                    .put(group.groupId, snapshot(group, now));
        }
        for (RTSRoutingSavedData.Rout rout : RTSRoutingSavedData.get(server.overworld()).groups()) {
            int count = rout.members().size();
            CombatState combat = COMBAT.get(rout.groupId);
            int reasons = rout.voluntary ? GroupBattleSnapshot.REASON_WITHDRAWING
                    : rout.rallying ? GroupBattleSnapshot.REASON_RALLYING : GroupBattleSnapshot.REASON_ROUTED;
            byOwner.computeIfAbsent(rout.ownerId, ignored -> new HashMap<>()).putIfAbsent(rout.groupId,
                    new GroupBattleSnapshot(count, combat == null ? count : combat.baseline,
                            combat != null ? combat.routedThisBattle : !rout.voluntary,
                            rout.rallying ? 36.0F : 0.0F,
                            rout.rallying ? MoraleMath.State.RALLYING.wire
                                    : rout.voluntary ? MoraleMath.State.STEADY.wire : MoraleMath.State.ROUTED.wire,
                            (float) cohesion(rout.groupId), 0.0F, -1.0F, 0.0F, Map.of(), 0.0F, 0.0F, 0.0F,
                            Encumbrance.LIGHT, 0.0F, -1.0F,
                            (rout.voluntary ? RegimentOrders.Order.WITHDRAW : RegimentOrders.Order.NONE).ordinal(),
                            ChargeSession.Phase.ENDED.ordinal(), reasons,
                            OfficerService.view(server.overworld(), rout.groupId, rout.ownerId)));
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            RTSCameraNetwork.CHANNEL.send(
                    PacketDistributor.PLAYER.with(() -> player),
                    new BattleStateSyncPacket(byOwner.getOrDefault(player.getUUID(), Map.of()))
            );
        }
    }

    private static GroupBattleSnapshot snapshot(GroupRuntime group, long now) {
        CombatState combat = COMBAT.get(group.groupId);
        RegimentState regiment = REGIMENTS.get(group.groupId);
        int persistentCount = persistentGroupSize(group.level, group.groupId, group.members.size());
        float morale = averageMorale(group.members);
        float exhaustion = group.averageExhaustion();
        int moraleState = combat != null ? combat.moraleState
                : regiment != null ? regiment.moraleState.wire : MoraleMath.next(MoraleMath.State.STEADY, morale, false).wire;
        double cohesion = regiment == null ? 1.0D : regiment.cohesion;
        float ammoPerShooter = group.shooters == 0 ? -1.0F : (float) group.shooterAmmo / group.shooters;
        double pooledRatio = group.totalCapacity <= 0.0D ? 0.0D : group.totalWeight / group.totalCapacity;
        int reasons = 0;
        if (moraleState == MoraleMath.State.WAVERING.wire) reasons |= GroupBattleSnapshot.REASON_WAVERING;
        if (cohesion < 0.5D) reasons |= GroupBattleSnapshot.REASON_DISORGANIZED;
        if (exhaustion >= ExhaustionStages.EXHAUSTED) reasons |= GroupBattleSnapshot.REASON_EXHAUSTED;
        if (ChargeManager.isCharging(group.groupId)) reasons |= GroupBattleSnapshot.REASON_CHARGING;
        if (ChargeManager.failedRecently(group.groupId)) reasons |= GroupBattleSnapshot.REASON_CHARGE_FAILED;
        if (group.shooters > 0 && group.shooterAmmo == 0) reasons |= GroupBattleSnapshot.REASON_OUT_OF_AMMUNITION;
        if (regiment != null && (regiment.reasons & CohesionMath.REASON_SHOCKED) != 0) reasons |= GroupBattleSnapshot.REASON_SHOCKED;
        if (regiment != null && (regiment.reasons & CohesionMath.REASON_FRAGMENTED) != 0) reasons |= GroupBattleSnapshot.REASON_FRAGMENTED;
        return new GroupBattleSnapshot(persistentCount, combat == null ? 0 : combat.baseline,
                combat != null && combat.routedThisBattle, morale, moraleState, (float) cohesion, exhaustion,
                ammoPerShooter, group.members.isEmpty() ? 0.0F : (float) group.shooters / group.members.size(),
                group.averageCapabilities(), group.averageWeight(), group.averageCapacity(), (float) pooledRatio,
                Encumbrance.of(pooledRatio), group.averageFood(), group.averageExperience(),
                RegimentOrderRegistry.order(group.groupId).ordinal(), ChargeManager.phase(group.groupId).ordinal(),
                reasons, OfficerService.view(group.level, group.groupId, group.ownerId));
    }

    private static void touchCombat(ServerLevel level, AbstractRecruitEntity recruit, long now) {
        UUID groupId = recruit.getGroup();
        if (groupId == null) return;
        int count = persistentGroupSize(level, groupId, 1);
        CombatState state = COMBAT.get(groupId);
        if (state == null || now - state.lastCombatTick > COMBAT_SESSION_TIMEOUT) {
            COMBAT.put(groupId, new CombatState(recruit.getOwnerUUID(), Math.max(1, count), count, now));
        } else {
            state.lastCombatTick = now;
        }
    }

    private static boolean carriesMoraleItem(AbstractRecruitEntity recruit) {
        return MoraleItemRegistry.carries(recruit);
    }

    private static boolean isMoraleBearer(AbstractRecruitEntity recruit) {
        return recruit != null && recruit.isAlive() && carriesMoraleItem(recruit);
    }

    /** Protect the real commander without making the entire Bodyguard abandon formation. */
    private static void rallyBodyguardGuard(ServerPlayer player, LivingEntity attacker) {
        if (player == null || attacker == null || !attacker.isAlive()) return;
        UUID groupId = BodyguardManager.getBodyguard(player);
        if (groupId == null) return;
        ServerLevel level = player.serverLevel();
        double radiusSq = BODYGUARD_GUARD_RADIUS * BODYGUARD_GUARD_RADIUS;
        List<AbstractRecruitEntity> defenders = new ArrayList<>();
        for (AbstractRecruitEntity recruit : RecruitSpatialIndex.nearby(level, player.position(), BODYGUARD_GUARD_RADIUS)) {
            if (!recruit.isAlive()
                    || !player.getUUID().equals(recruit.getOwnerUUID())
                    || !groupId.equals(recruit.getGroup()) || recruit.isAlliedTo(attacker)
                    || recruit.distanceToSqr(player) > radiusSq) {
                continue;
            }
            defenders.add(recruit);
        }
        defenders.sort(Comparator.comparingDouble(recruit -> recruit.distanceToSqr(attacker)));
        int assigned = 0;
        for (AbstractRecruitEntity defender : defenders) {
            if (assigned >= BODYGUARD_GUARD_COUNT) break;
            LivingEntity current = defender.getTarget();
            if (current != null && current.isAlive() && current != attacker
                    && defender.distanceToSqr(current) <= defender.distanceToSqr(attacker) + 3.0D) {
                continue;
            }
            defender.setTarget(attacker);
            assigned++;
        }
    }

    /**
     * A standard bearer being struck is treated as an emergency local protection event.
     * Only the nearest few groupmates are redirected, and we deliberately leave their formation
     * movement/hold flags intact so the whole line does not collapse into a dog-pile.
     */
    private static void rallyStandardGuard(ServerLevel level, AbstractRecruitEntity bearer, LivingEntity attacker) {
        if (level == null || bearer == null || attacker == null || bearer.getGroup() == null) return;
        double radiusSq = STANDARD_GUARD_RADIUS * STANDARD_GUARD_RADIUS;
        List<AbstractRecruitEntity> defenders = new ArrayList<>();
        for (AbstractRecruitEntity recruit : RecruitSpatialIndex.nearby(level, bearer.position(), STANDARD_GUARD_RADIUS)) {
            if (recruit == bearer || !recruit.isAlive()
                    || !bearer.getGroup().equals(recruit.getGroup()) || recruit.isAlliedTo(attacker)
                    || recruit.distanceToSqr(bearer) > radiusSq) {
                continue;
            }
            defenders.add(recruit);
        }
        defenders.sort(Comparator.comparingDouble(recruit -> recruit.distanceToSqr(attacker)));
        int assigned = 0;
        for (AbstractRecruitEntity defender : defenders) {
            if (assigned >= STANDARD_GUARD_COUNT) break;
            LivingEntity current = defender.getTarget();
            // Do not pull a soldier off an equally immediate life-or-death melee unless the
            // standard's attacker is clearly the more urgent threat.
            if (current != null && current.isAlive() && current != attacker
                    && defender.distanceToSqr(current) <= defender.distanceToSqr(attacker) + 4.0D) {
                continue;
            }
            defender.setTarget(attacker);
            assigned++;
        }
    }

    /**
     * Positive morale changes only (rally, recovery). Negative events go through
     * {@link #applyShock} so they share one ledger, Resolve scaling and dedupe.
     */
    public static void adjustGroupMorale(ServerLevel level, UUID groupId, float delta) {
        if (level == null || groupId == null || Math.abs(delta) < 1.0E-5F) return;
        if (delta < 0.0F) {
            applyShock(level, groupId, null, -delta);
            return;
        }
        // Dispatch the execution body, never this method: inline on the server thread, queued
        // from a worker thread, exactly once either way.
        ServerThreadGate.defer(level, () -> writeMorale(level, groupId, delta));
    }

    public static void recoverFatigue(AbstractRecruitEntity recruit, double amount) {
        if (recruit == null || RoutedGroupManager.isRouting(recruit)) return;
        TroopStatService.SoldierStats stats = TroopStatService.current(recruit);
        double recovery = stats.fatigueRecoveryMultiplier()
                * CapabilityMath.exhaustionRecoveryFactor(stats.value(Capability.ENDURANCE));
        storeFatigue(recruit, recruit.getPersistentData().getDouble(FATIGUE_KEY) - Math.max(0, amount) * recovery);
    }

    private static boolean groupHasMoraleItem(ServerLevel level, UUID groupId) {
        for (AbstractRecruitEntity recruit : RecruitSpatialIndex.group(level, groupId)) {
            if (recruit.isAlive()
                    && groupId.equals(recruit.getGroup())
                    && MoraleItemRegistry.carries(recruit)) {
                return true;
            }
        }
        return false;
    }

    private static int persistentGroupSize(ServerLevel level, UUID groupId, int fallback) {
        if (level == null || groupId == null) return Math.max(0, fallback);
        for (RecruitsGroup group : RecruitsGroupsSaveData.get(level).getAllGroups()) {
            if (group != null && groupId.equals(group.getUUID()) && !group.removed) {
                return Math.max(0, group.getSize());
            }
        }
        return Math.max(0, fallback);
    }

    private static float averageMorale(List<AbstractRecruitEntity> members) {
        if (members == null || members.isEmpty()) return 0.0F;
        float total = 0.0F;
        int count = 0;
        for (AbstractRecruitEntity recruit : members) {
            if (recruit == null || !recruit.isAlive()) continue;
            total += Math.max(0.0F, Math.min(100.0F, recruit.getMorale()));
            count++;
        }
        return count == 0 ? 0.0F : total / count;
    }

    private static Vec3 centre(List<AbstractRecruitEntity> members) {
        double x = 0.0D, y = 0.0D, z = 0.0D;
        for (AbstractRecruitEntity member : members) { x += member.getX(); y += member.getY(); z += member.getZ(); }
        int n = Math.max(1, members.size());
        return new Vec3(x / n, y / n, z / n);
    }

    private static void notifyAdvisor(ServerPlayer player, AdvisorEvent event, int cooldown, long now) {
        if (player == null || event == null || !BodyguardManager.isRtsActive(player)) return;
        String key = player.getUUID() + ":" + event.name();
        long last = ADVISOR_COOLDOWNS.getOrDefault(key, Long.MIN_VALUE / 4);
        if (now - last < cooldown) return;
        ADVISOR_COOLDOWNS.put(key, now);
        RTSCameraNetwork.CHANNEL.send(
                PacketDistributor.PLAYER.with(() -> player),
                new AdvisorEventPacket(event)
        );
    }

    public static void clearPlayer(UUID playerId) {
        if (playerId == null) return;
        ADVISOR_COOLDOWNS.keySet().removeIf(key -> key.startsWith(playerId.toString() + ":"));
    }

    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide && event.getEntity() instanceof AbstractRecruitEntity recruit) {
            LAST_POSITIONS.remove(recruit.getUUID());
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        LAST_POSITIONS.clear();
        COMBAT.clear();
        REGIMENTS.clear();
        SHOCKS.clear();
        ADVISOR_COOLDOWNS.clear();
        tickCounter = 0;
    }

    /** Persistent-per-session regiment conditions (runtime cache; rebuilt after restart). */
    private static final class RegimentState {
        double cohesion = 1.0D;
        int reasons;
        double resolve = 35.0D;
        double discipline = 30.0D;
        MoraleMath.State moraleState = MoraleMath.State.STEADY;
        MemberCohesion members;
    }

    /**
     * Per-member result of the latest cohesion sample (server thread). Deviation is NaN for every
     * member when the regiment was not slot-controlled during that sample.
     */
    public record MemberCohesion(UUID[] ids, double[] deviation, boolean[] isolated, double tolerance,
                                 boolean slotControlled, long tick) {
        public int indexOf(UUID id) {
            for (int i = 0; i < ids.length; i++) if (ids[i].equals(id)) return i;
            return -1;
        }
    }

    /** The display-only experience index of one soldier sample; NaN when no training was sampled. */
    public static double experienceIndex(TroopStatService.SoldierStats statistics) {
        if (statistics == null || statistics.training() == null) return Double.NaN;
        boolean[] available = new boolean[Capability.TRAINABLE.length];
        for (int i = 0; i < available.length; i++) {
            CapabilityValue value = statistics.capabilities().get(Capability.TRAINABLE[i]);
            available[i] = value != null && value.available();
        }
        return InspectionPolicy.experienceIndex(statistics.training(), statistics.role(), available);
    }

    /** Latest per-member cohesion geometry for a regiment, or null. Server thread. */
    public static MemberCohesion memberCohesion(UUID groupId) {
        RegimentState state = groupId == null ? null : REGIMENTS.get(groupId);
        return state == null ? null : state.members;
    }

    /** Current exhaustion of one soldier from the exhaustion owner's own store. Server thread. */
    public static double exhaustion(AbstractRecruitEntity recruit) {
        return recruit == null ? Double.NaN : recruit.getPersistentData().getDouble(FATIGUE_KEY);
    }

    private static final class GroupRuntime {
        final UUID groupId;
        final UUID ownerId;
        final ServerLevel level;
        final List<AbstractRecruitEntity> members = new ArrayList<>();
        final EnumMap<Capability, double[]> totals = new EnumMap<>(Capability.class);
        final EnumMap<Capability, Integer> available = new EnumMap<>(Capability.class);
        double totalWeight;
        double totalCapacity;
        double totalFood;
        double totalExhaustion;
        double totalExperience;
        int experienceSamples;
        int shooters;
        long shooterAmmo;

        GroupRuntime(UUID groupId, UUID ownerId, ServerLevel level) {
            this.groupId = groupId;
            this.ownerId = ownerId;
            this.level = level;
        }

        void add(AbstractRecruitEntity recruit, TroopStatService.SoldierStats statistics) {
            members.add(recruit);
            if (statistics == null) return;
            for (Map.Entry<Capability, CapabilityValue> entry : statistics.capabilities().entrySet()) {
                CapabilityValue v = entry.getValue();
                if (!v.available()) continue;
                double[] t = totals.computeIfAbsent(entry.getKey(), ignored -> new double[5]);
                t[0] += v.base(); t[1] += v.training(); t[2] += v.equipment(); t[3] += v.condition(); t[4] += v.value();
                available.merge(entry.getKey(), 1, Integer::sum);
            }
            if (statistics.capabilities().getOrDefault(Capability.MISSILE_SKILL,
                    CapabilityValue.unavailable(Capability.MISSILE_SKILL)).available()) {
                shooters++;
                shooterAmmo += Math.max(0, statistics.ammunition());
            }
            totalWeight += statistics.carriedWeight();
            totalCapacity += statistics.capacity();
            totalFood += statistics.food();
            totalExhaustion += statistics.exhaustion();
            double experience = experienceIndex(statistics);
            if (Double.isFinite(experience)) {
                totalExperience += experience;
                experienceSamples++;
            }
        }

        float averageExperience() {
            return experienceSamples == 0 ? -1.0F : (float) (totalExperience / experienceSamples);
        }

        double average(Capability capability) {
            double[] t = totals.get(capability);
            Integer n = available.get(capability);
            return t == null || n == null || n == 0 ? 0.0D : t[4] / n;
        }

        Map<Capability, CapabilityValue> averageCapabilities() {
            EnumMap<Capability, CapabilityValue> result = new EnumMap<>(Capability.class);
            for (Capability capability : Capability.values()) {
                double[] t = totals.get(capability);
                Integer n = available.get(capability);
                if (t == null || n == null || n == 0) {
                    result.put(capability, CapabilityValue.unavailable(capability));
                    continue;
                }
                result.put(capability, new CapabilityValue(capability, true, t[0] / n, t[1] / n, t[2] / n, t[3] / n, t[4] / n));
            }
            return result;
        }

        Vec3 centre() { return BattleMechanicsManager.centre(members); }
        float averageExhaustion() { return members.isEmpty() ? 0.0F : (float) (totalExhaustion / members.size()); }
        float averageWeight() { return members.isEmpty() ? 0.0F : (float) (totalWeight / members.size()); }
        float averageCapacity() { return members.isEmpty() ? 0.0F : (float) (totalCapacity / members.size()); }
        float averageFood() { return members.isEmpty() ? 0.0F : (float) (totalFood / members.size()); }
    }

    private static final class CombatState {
        final UUID ownerId;
        final int baseline;
        final long started;
        int lastCount;
        long lastCombatTick;
        int moraleState;
        boolean tiredWarned;
        boolean exhaustedWarned;
        /** True once this group UUID has routed during this combat session. */
        boolean routedThisBattle;
        /** One-shot gate for UNIT_ROUT advisor audio in this combat session. */
        boolean routAdvisorTriggered;

        CombatState(UUID ownerId, int baseline, int lastCount, long lastCombatTick) {
            this.ownerId = ownerId;
            this.baseline = baseline;
            this.lastCount = lastCount;
            this.lastCombatTick = lastCombatTick;
            this.started = lastCombatTick;
        }
    }
}
