package ee.lastpagans.recruitsrtscamera.battle;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.entities.HorsemanEntity;
import com.talhanation.recruits.entities.CommanderEntity;
import com.talhanation.recruits.entities.SiegeEngineerEntity;
import com.talhanation.recruits.world.RecruitsGroup;
import com.talhanation.recruits.world.RecruitsGroupsSaveData;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.animation.CommanderAnimationHints;
import ee.lastpagans.recruitsrtscamera.combat.TacticalCombatManager;
import ee.lastpagans.recruitsrtscamera.formation.FormationRuntime;
import ee.lastpagans.recruitsrtscamera.combat.RTSGroupAttackManager;
import ee.lastpagans.recruitsrtscamera.movement.RTSMovementBoostManager;
import ee.lastpagans.recruitsrtscamera.command.BattlefieldReports;
import ee.lastpagans.recruitsrtscamera.network.BattleStateSyncPacket;
import ee.lastpagans.recruitsrtscamera.network.RTSCameraNetwork;
import ee.lastpagans.recruitsrtscamera.persistence.RTSBattleSavedData;
import ee.lastpagans.recruitsrtscamera.persistence.RTSOfficerSavedData;
import ee.lastpagans.recruitsrtscamera.persistence.RTSRoutingSavedData;
import ee.lastpagans.recruitsrtscamera.regiment.BattleRecord;
import ee.lastpagans.recruitsrtscamera.regiment.MoraleRecovery;
import ee.lastpagans.recruitsrtscamera.regiment.PressureMath;
import ee.lastpagans.recruitsrtscamera.regiment.TrainingMath;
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
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.Projectile;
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
 * regiment, derived from real positions), morale shocks (one ledger per regiment; Resolve
 * applied once per soldier), morale recovery (the only positive morale writer for RTS-managed
 * recruits, see {@link MoraleAuthority}), the debounced battlefield pressure sampler, morale
 * state with hysteresis and confirmation, rout contagion (local only), battle records (verified
 * deaths, persisted in {@link RTSBattleSavedData}) and the regiment snapshot sent to owners.
 * Charge sessions are advanced from here but owned by {@link ChargeManager}; officers and
 * command by {@link OfficerService}; drill and rest by {@link DrillService}.</p>
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BattleMechanicsManager {
    public static final String FATIGUE_KEY = "RecruitsRTSCameraFatigue";
    private static final String FATIGUE_STAGE_KEY = "RecruitsRTSCameraFatigueStage";
    private static final UUID FATIGUE_SPEED_ID = RTSModifierIds.EXHAUSTION_SPEED;

    private static final int SAMPLE_INTERVAL = 5;
    /** Grace for a combat session whose regiment is no longer loaded (unload is not a battle end). */
    private static final int COMBAT_SESSION_TIMEOUT = 20 * 25;
    /** Hostile damage within this many ticks counts as a current threat. */
    private static final long RECENT_DAMAGE_TICKS = 100L;
    /** The general's death shakes only regiments whose centre is within this distance. */
    private static final double GENERAL_DEATH_RADIUS = 48.0D;
    /** The single bounded standard resistance for soldiers near a living bearer of their own regiment. */
    public static final double STANDARD_RESISTANCE = 0.85D;
    private static final int MAX_THREAT_SCAN = 256;
    private static final int MAX_CONTAGION_TARGETS = 16;
    private static final double WAVERING_DISCIPLINE_PENALTY = 15.0D;
    public static final double STANDARD_GUARD_RADIUS = 10.0D;
    private static final int STANDARD_GUARD_COUNT = 4;
    private static final double BODYGUARD_GUARD_RADIUS = 12.0D;
    private static final int BODYGUARD_GUARD_COUNT = 6;
    /** Raw (pre-Resolve) shock magnitudes. Provisional; see docs/REGIMENT_SYSTEM.md. */
    private static final double STANDARD_FALLEN_SHOCK = 10.0D;
    private static final double OFFICER_DEATH_SHOCK = 22.0D;
    private static final double GENERAL_DEATH_SHOCK = 24.0D;
    private static final double FATIGUE_GAIN_SCALE = 1.0D / 2.3D;
    private static final double DEFAULT_SPACING = 1.4D;

    private static final Map<UUID, Vec3> LAST_POSITIONS = new ConcurrentHashMap<>();
    private static final Map<UUID, CombatState> COMBAT = new ConcurrentHashMap<>();
    private static final Map<UUID, RegimentState> REGIMENTS = new ConcurrentHashMap<>();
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
        if (tickCounter % 20 == 0) sampleSecond(runtime, now);
        updateCombatStates(server, runtime, now);
        List<OfficerService.Regiment> regiments = new ArrayList<>();
        for (GroupRuntime group : runtime.values()) {
            CombatState combat = COMBAT.get(group.groupId);
            RegimentState st = REGIMENTS.get(group.groupId);
            regiments.add(new OfficerService.Regiment(group.groupId, group.ownerId, group.level, group.members,
                    combat != null || (st != null && st.threatened),
                    RoutedGroupManager.isGroupRouting(group.groupId), group.averageExhaustion(), group.averageFood()));
        }
        OfficerService.onSample(regiments, now);
        DrillService.onSample(regiments, now);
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
        boolean projectile = event.getSource().getDirectEntity() instanceof Projectile;
        // Combat-session bookkeeping and guard rallies touch shared maps and other entities:
        // server thread only. A worker-thread hurt event is replayed at the next drain.
        ServerThreadGate.defer(victim.level(), () -> handleHurt(victim, attacker, amount, projectile));
    }

    private static void handleHurt(LivingEntity victim, LivingEntity attacker, float amount, boolean projectile) {
        long now = victim.level().getGameTime();
        // The attacking regiment genuinely fought: a participant of its battle.
        if (attacker instanceof AbstractRecruitEntity striker && striker.getGroup() != null
                && striker.getOwnerUUID() != null && amount > 0.0F && !striker.isAlliedTo(victim)
                && !(victim instanceof AbstractRecruitEntity v && striker.getOwnerUUID().equals(v.getOwnerUUID()))
                && striker.level() instanceof ServerLevel strikerLevel) {
            BattleRecord record = battle(strikerLevel, striker.getGroup(), now);
            if (record != null) {
                record.participant(striker.getUUID(), TroopStatService.role(striker));
                record.exchange();
                record.touch(now);
            }
            RegimentState st = REGIMENTS.computeIfAbsent(striker.getGroup(), id -> new RegimentState());
            st.lastContactTick = now;
        }

        if (victim instanceof ServerPlayer player) {
            if ((BodyguardManager.isRtsActive(player) || BodyguardManager.getBodyguard(player) != null)
                    && amount > 0.0F) {
                if (attacker != null && !player.isAlliedTo(attacker)) {
                    rallyBodyguardGuard(player, attacker);
                }
            }
            return;
        }

        if (!(victim instanceof AbstractRecruitEntity recruit) || recruit.getOwnerUUID() == null) return;
        UUID groupId = recruit.getGroup();
        if (groupId == null) return;
        boolean hostile = attacker != null && attacker != recruit && !recruit.isAlliedTo(attacker)
                && !(attacker instanceof AbstractRecruitEntity a && recruit.getOwnerUUID().equals(a.getOwnerUUID()))
                && !recruit.getOwnerUUID().equals(attacker.getUUID());
        if (hostile && amount > 0.0F) {
            touchCombat((ServerLevel) recruit.level(), recruit, now);
            RegimentState st = REGIMENTS.computeIfAbsent(groupId, id -> new RegimentState());
            st.lastHurtTick = now;
            if (projectile) st.projectileHits = Math.min(10_000, st.projectileHits + 1);
            BattleRecord record = battle((ServerLevel) recruit.level(), groupId, now);
            if (record != null) {
                record.participant(recruit.getUUID(), TroopStatService.role(recruit));
                record.exchange();
                record.touch(now);
            }
        }

        ServerPlayer owner = recruit.level().getServer().getPlayerList().getPlayer(recruit.getOwnerUUID());
        if (recruit instanceof SiegeEngineerEntity && owner != null && hostile && amount > 0.0F) {
            BattlefieldReports.report((ServerLevel) recruit.level(), groupId, owner.getUUID(), BattlefieldReports.Report.ENGINES_ATTACKED);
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
            if (!(recruit.level() instanceof ServerLevel level)) return;
            UUID groupId = recruit.getGroup();
            // Assignment authority first: was this the assigned officer of his regiment?
            UUID assignedGroup = recruit instanceof CommanderEntity
                    ? RTSOfficerSavedData.get(level).groupOf(recruit.getUUID()) : null;
            if (groupId != null && recruit.getOwnerUUID() != null) {
                recordCasualty(level, recruit, groupId);
                confirmDestroyed(level, recruit, groupId);
            }
            if (groupId != null && carriesMoraleItem(recruit)) {
                // Losing the standard is a one-time shock, not a permanent aura penalty. The
                // standard resistance disappears because the dead bearer no longer carries it.
                applyShock(level, groupId, "standard:" + recruit.getUUID(), STANDARD_FALLEN_SHOCK);
            }
            if (assignedGroup != null) {
                // Only the assigned officer's death is a command shock, and only to his regiment.
                // A Commander Recruit who merely stands in the group is an ordinary casualty.
                applyShock(level, assignedGroup, "officer:" + recruit.getUUID(), OFFICER_DEATH_SHOCK);
                BattlefieldReports.critical(level, recruit.getOwnerUUID(), recruit.position(),
                        BattlefieldReports.Critical.OFFICER_FALLEN, recruit.getName().getString() + " of "
                                + ee.lastpagans.recruitsrtscamera.command.GroupLookup.name(level, assignedGroup));
            }
            if (recruit instanceof CommanderEntity) OfficerService.onOfficerDeath(level, recruit.getUUID());
            return;
        }

        if (!(dead instanceof ServerPlayer player)) return;
        if (!BodyguardManager.isRtsActive(player) && BodyguardManager.getBodyguard(player) == null) return;
        ServerLevel level = player.serverLevel();
        // The general's death is a local event: only his regiments that could see it.
        Set<UUID> shockedGroups = new HashSet<>();
        for (AbstractRecruitEntity recruit : RecruitSpatialIndex.nearby(level, player.position(), GENERAL_DEATH_RADIUS)) {
            if (recruit.isAlive() && player.getUUID().equals(recruit.getOwnerUUID()) && recruit.getGroup() != null
                    && recruit.distanceToSqr(player) <= GENERAL_DEATH_RADIUS * GENERAL_DEATH_RADIUS) {
                shockedGroups.add(recruit.getGroup());
            }
        }
        for (UUID groupId : shockedGroups) {
            applyShock(level, groupId, "general:" + player.getUUID(), GENERAL_DEATH_SHOCK);
        }
        BodyguardManager.setRtsActive(player, false);
    }

    /**
     * One verified death, counted once into the regiment's battle record. The casualty curve is
     * applied as an increment against committed strength, plus the bounded rapid-loss premium.
     */
    private static void recordCasualty(ServerLevel level, AbstractRecruitEntity recruit, UUID groupId) {
        long now = level.getGameTime();
        RTSBattleSavedData data = RTSBattleSavedData.get(level);
        BattleRecord record = data.battle(groupId);
        if (record == null) {
            // A death outside an active battle opens one only if it came from a hostile.
            LivingEntity killer = recruit.getLastHurtByMob();
            boolean hostile = killer != null && killer.isAlive() && !recruit.isAlliedTo(killer)
                    && !(killer instanceof AbstractRecruitEntity k && recruit.getOwnerUUID().equals(k.getOwnerUUID()));
            if (!hostile) return;
            record = battle(level, groupId, now);
            if (record == null) return;
        }
        record.reconcileStrength(liveCount(level, groupId) + 1);
        double shock = record.recordLoss(recruit.getUUID(), now, RTSServerConfig.CASUALTY_SHOCK_SCALE.get());
        REGIMENTS.computeIfAbsent(groupId, id -> new RegimentState()).lastLossTick = now;
        data.changed();
        if (shock > 0.0D) applyShock(level, groupId, "casualties:" + record.battleId + ":" + recruit.getUUID(), shock);
    }

    /** The regiment's current battle, opened with its present strength if none exists. */
    private static BattleRecord battle(ServerLevel level, UUID groupId, long now) {
        RTSBattleSavedData data = RTSBattleSavedData.get(level);
        BattleRecord record = data.battle(groupId);
        if (record != null) return record;
        return data.ensure(groupId, Math.max(1, liveCount(level, groupId)), now);
    }

    private static int liveCount(ServerLevel level, UUID groupId) {
        int count = 0;
        for (AbstractRecruitEntity member : RecruitSpatialIndex.group(level, groupId)) {
            if (member.isAlive() && groupId.equals(member.getGroup())) count++;
        }
        return Math.max(count, persistentGroupSize(level, groupId, 0));
    }

    private static Map<UUID, GroupRuntime> collectAndUpdateFatigue(MinecraftServer server) {
        Map<UUID, GroupRuntime> groups = new HashMap<>();
        for (ServerLevel level : server.getAllLevels()) {
            for (AbstractRecruitEntity recruit : RecruitRuntimeRegistry.loaded(level)) {
                if (!recruit.isAlive() || recruit.getGroup() == null || recruit.getOwnerUUID() == null) continue;
                if (RoutedGroupManager.isRouting(recruit)) {
                    // Fleeing men keep real exhaustion: running tires them, a rout is no rest.
                    updateFatigue(recruit);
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
        if (groupId != null && DrillService.isDrilling(groupId)) {
            // Drill is exertion, charged once here (the single exhaustion owner).
            fatigue += RTSServerConfig.DRILL_EXHAUSTION_PER_MINUTE.get() * SAMPLE_INTERVAL / 1200.0D
                    * CapabilityMath.exhaustionGainFactor(endurance);
        } else if (RoutedGroupManager.isRouting(recruit) && moved > 0.035D) {
            fatigue += 0.06D * gain;
        } else if (hasty && moved > 0.035D) {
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
            int slotted = 0;
            boolean moving = false;
            boolean fighting = false;
            for (int i = 0; i < n; i++) {
                AbstractRecruitEntity member = group.members.get(i);
                Entity body = member.getVehicle() != null ? member.getVehicle() : member;
                x[i] = body.getX();
                z[i] = body.getZ();
                RecruitRuntimeBrain brain = RecruitRuntimeRegistry.brain(member);
                Vec3 slot = brain.authority() == RecruitRuntimeBrain.MovementAuthority.RTS_FORMATION ? brain.desiredSlot() : null;
                if (slot == null) { sx[i] = Double.NaN; sz[i] = Double.NaN; }
                else { sx[i] = slot.x; sz[i] = slot.z; slotted++; }
                Vec3 velocity = brain.desiredVelocity();
                if (velocity != null && velocity.horizontalDistanceSqr() > 0.0025D) moving = true;
                if (member.getTarget() != null && member.distanceToSqr(member.getTarget()) < 36.0D) fighting = true;
            }
            CohesionMath.Activity activity = ChargeManager.isCharging(group.groupId) ? CohesionMath.Activity.CHARGING
                    : fighting ? CohesionMath.Activity.ENGAGED
                    : moving ? CohesionMath.Activity.MARCHING : CohesionMath.Activity.HOLDING;
            CohesionMath.MemberGeometry geometry = new CohesionMath.MemberGeometry();
            // Partial slot references: members without slot authority (a fighting front-rank
            // man, a straggler) fall back to body geometry instead of discarding every slot.
            boolean slots = slotted > 0;
            CohesionMath.Sample sample = CohesionMath.sample(x, z, slots ? sx : null, slots ? sz : null,
                    DEFAULT_SPACING, activity, geometry);
            UUID[] ids = new UUID[n];
            for (int i = 0; i < n; i++) ids[i] = group.members.get(i).getUUID();
            // Retained only for the read-only inspection overlay; nothing reads it for AI.
            state.members = new MemberCohesion(ids, geometry.deviation, geometry.isolated, geometry.tolerance, slots, now);
            double previous = state.cohesion;
            // Wavering men hold their ranks less well: a real behavioural consequence.
            double discipline = state.machine.state() == MoraleMath.State.WAVERING
                    ? Math.max(0.0D, state.discipline - WAVERING_DISCIPLINE_PENALTY) : state.discipline;
            state.cohesion = CohesionMath.smooth(previous, sample.raw(), seconds, discipline);
            boolean shocked = now - SHOCKS.lastShockTick(group.groupId) < 60L;
            state.reasons = CohesionMath.reasons(previous, state.cohesion, sample, shocked);
            ChargeManager.sample(group.level, group.groupId, group.members, state.cohesion,
                    group.averageExhaustion(), group.average(Capability.MOBILITY), SAMPLE_INTERVAL);
        }
    }

    /** Last sampled Discipline capability of a regiment (30 when never sampled). Any thread. */
    public static double discipline(UUID groupId) {
        RegimentState state = groupId == null ? null : REGIMENTS.get(groupId);
        return state == null ? 30.0D : state.discipline;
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
     * The one entry point for negative morale events. Every shock is keyed and admitted once to
     * the regiment's ledger (deduplication, nuisance damping, finite bound). The admitted raw
     * shock is then attenuated once per soldier by that soldier's own Resolve, and by the single
     * bounded standard resistance for men near a living standard bearer of their regiment.
     * Safe to call from any thread.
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

        @Override public double applyShock(UUID groupId, double rawShock) {
            List<AbstractRecruitEntity> members = RecruitSpatialIndex.group(level, groupId);
            List<AbstractRecruitEntity> bearers = standardBearers(members, groupId);
            double total = 0.0D;
            int affected = 0;
            for (AbstractRecruitEntity member : members) {
                if (!member.isAlive() || !groupId.equals(member.getGroup())) continue;
                TroopStatService.SoldierStats stats = TroopStatService.cached(member, 200L);
                double resolve = stats == null ? 35.0D : stats.value(Capability.RESOLVE);
                double delta = MoraleMath.resolvedShock(rawShock, resolve);
                if (coveredByStandard(member, bearers)) delta *= STANDARD_RESISTANCE;
                MoraleAuthority.write(member, (float) (member.getMorale() + delta));
                total += delta;
                affected++;
            }
            return affected == 0 ? 0.0D : total / affected;
        }
    }

    /** Living bearers of a morale item serving in this regiment. */
    private static List<AbstractRecruitEntity> standardBearers(List<AbstractRecruitEntity> members, UUID groupId) {
        List<AbstractRecruitEntity> bearers = new ArrayList<>(2);
        for (AbstractRecruitEntity member : members) {
            if (member.isAlive() && groupId.equals(member.getGroup()) && carriesMoraleItem(member)) bearers.add(member);
        }
        return bearers;
    }

    /** The one rule for standard resistance: within {@link #STANDARD_GUARD_RADIUS} of a living bearer. */
    private static boolean coveredByStandard(AbstractRecruitEntity member, List<AbstractRecruitEntity> bearers) {
        double standardSq = STANDARD_GUARD_RADIUS * STANDARD_GUARD_RADIUS;
        for (AbstractRecruitEntity bearer : bearers) {
            if (bearer.distanceToSqr(member) <= standardSq) return true;
        }
        return false;
    }

    /** Living men of the regiment the standard resistance currently covers (modifier display). */
    static int standardCoverage(List<AbstractRecruitEntity> members, UUID groupId) {
        if (members == null || groupId == null) return 0;
        List<AbstractRecruitEntity> bearers = standardBearers(members, groupId);
        if (bearers.isEmpty()) return 0;
        int covered = 0;
        for (AbstractRecruitEntity member : members) {
            if (member.isAlive() && groupId.equals(member.getGroup()) && coveredByStandard(member, bearers)) covered++;
        }
        return covered;
    }

    /** Recent admitted shocks of a regiment (diagnostics). */
    public static List<MoraleShockService.ShockRecord> shockHistory(UUID groupId) { return SHOCKS.history(groupId); }

    private static void updateCombatStates(MinecraftServer server, Map<UUID, GroupRuntime> runtime, long now) {
        Set<UUID> seen = new HashSet<>();
        for (GroupRuntime group : runtime.values()) {
            seen.add(group.groupId);
            RegimentState regiment = REGIMENTS.computeIfAbsent(group.groupId, id -> new RegimentState());
            boolean fighting = regiment.threatened || now - regiment.lastContactTick < RECENT_DAMAGE_TICKS;
            CombatState state = COMBAT.get(group.groupId);
            if (fighting && state == null) {
                BattleRecord record = battle(group.level, group.groupId, now);
                state = new CombatState(group.ownerId, record == null ? group.members.size() : record.committed(),
                        group.members.size(), now);
                COMBAT.put(group.groupId, state);
            }
            if (state != null && fighting) state.lastCombatTick = now;
            BattleRecord record = RTSBattleSavedData.get(group.level).battle(group.groupId);
            if (record != null) record.reconcileStrength(group.members.size());

            int moraleState = applyMoraleState(group, averageMorale(group.members), state, record, now);
            if (state == null) continue;
            state.moraleState = moraleState;
            if (moraleState == MoraleMath.State.ROUTED.wire) state.lastCombatTick = now;

            float fatigue = group.averageExhaustion();
            if (fatigue >= ExhaustionStages.EXHAUSTED && !state.exhaustedWarned) {
                state.exhaustedWarned = true;
                BattlefieldReports.report(group.level, group.groupId, group.ownerId, BattlefieldReports.Report.EXHAUSTED);
            }
            officerReports(group, regiment, state, record, moraleState, now);

            // A battle ends only after a continuous verified safe window, never after a lull.
            if (moraleState != MoraleMath.State.ROUTED.wire && !RoutedGroupManager.isGroupRouting(group.groupId)
                    && regiment.safe.seconds() >= RTSServerConfig.BATTLE_END_SAFE_SECONDS.get()) {
                endSession(group.level, group.groupId, state);
                COMBAT.remove(group.groupId, state);
            }
        }

        for (Map.Entry<UUID, CombatState> entry : List.copyOf(COMBAT.entrySet())) {
            if (seen.contains(entry.getKey())) continue;
            CombatState state = entry.getValue();
            // A regiment that is merely no longer loaded is not reported as destroyed; confirmed
            // destruction is decided from verified deaths in handleDeath.
            // Unloaded (not routing): forget the runtime session; the persisted battle record
            // stays, so an unload neither ends the battle nor erases its losses.
            if (now - state.lastCombatTick > COMBAT_SESSION_TIMEOUT && !RoutedGroupManager.isGroupRouting(entry.getKey())) {
                COMBAT.remove(entry.getKey(), state);
            }
        }
    }

    /** Close the regiment's battle record and award credible officer battle service once. */
    private static void endSession(ServerLevel level, UUID groupId, CombatState state) {
        BattleRecord record = RTSBattleSavedData.get(level).end(groupId);
        UUID owner = state != null ? state.ownerId : null;
        if (record != null && owner != null) OfficerService.onBattleEnded(level, groupId, owner, record);
        RegimentState regiment = REGIMENTS.get(groupId);
        if (regiment != null) {
            regiment.contagionEpisode = -1;
            if (regiment.machine.state() != MoraleMath.State.ROUTED) {
                regiment.lastRoutReason = null;
            }
        }
    }

    private static int applyMoraleState(GroupRuntime group, float morale, CombatState combat, BattleRecord record, long now) {
        RegimentState regiment = REGIMENTS.computeIfAbsent(group.groupId, id -> new RegimentState());
        boolean trapped = archerMajorityInMelee(group);
        boolean crushing = SHOCKS.lastCrushingTick(group.groupId) >= now - SAMPLE_INTERVAL;
        boolean alreadyRouting = RoutedGroupManager.isGroupRouting(group.groupId);
        boolean voluntary = alreadyRouting && RoutedGroupManager.isVoluntary(group.groupId);
        MoraleMath.State next = regiment.machine.sample(morale, trapped, crushing);
        // Rout is a battlefield collapse: a regiment that is not in or just out of battle (for
        // example one starving in camp) wavers instead of fleeing from nothing.
        boolean inBattle = combat != null || record != null || regiment.threatened;
        if (next == MoraleMath.State.ROUTED && !inBattle) {
            regiment.machine.rallied();
            next = MoraleMath.State.WAVERING;
        }
        if (next == MoraleMath.State.ROUTED || (alreadyRouting && !voluntary)) {
            if (combat == null) {
                BattleRecord opened = battle(group.level, group.groupId, now);
                combat = new CombatState(group.ownerId, opened == null ? group.members.size() : opened.committed(),
                        group.members.size(), now);
                COMBAT.put(group.groupId, combat);
            }
            BattleRecord current = RTSBattleSavedData.get(group.level).battle(group.groupId);
            combat.moraleState = MoraleMath.State.ROUTED.wire;
            combat.routedThisBattle = true;
            combat.lastCombatTick = now;
            if (!alreadyRouting) {
                regiment.lastRoutReason = crushing ? "crushing shock" : trapped ? "missile troops trapped in melee"
                        : "morale " + String.format(java.util.Locale.ROOT, "%.1f", morale) + " below "
                        + MoraleMath.routThreshold(false);
                if (current != null) {
                    current.markRouted();
                    RTSBattleSavedData.get(group.level).changed();
                }
            }
            if (!alreadyRouting && !combat.routReported) {
                // Involuntary panic begins locally; only the news of it travels to the marshal.
                combat.routReported = true;
                BattlefieldReports.critical(group.level, group.groupId, group.ownerId, BattlefieldReports.Critical.BROKEN);
                reportBrokenLine(group);
            }
            RoutedGroupManager.begin(group.level, group.groupId, group.ownerId, group.members, false);
            int episode = current == null ? 0 : current.routEpisodes();
            if (regiment.contagionEpisode != episode) {
                regiment.contagionEpisode = episode;
                spreadRout(group, episode);
            }
            return MoraleMath.State.ROUTED.wire;
        }
        if (next == MoraleMath.State.WAVERING) {
            for (AbstractRecruitEntity recruit : group.members) {
                CommanderAnimationHints.offer(recruit, CommanderAnimationHints.Hint.WAVERING, SAMPLE_INTERVAL + 8);
            }
        }
        return next.wire;
    }

    /** Current live morale state of a regiment (server side). */
    public static MoraleMath.State moraleState(UUID groupId) {
        if (groupId == null) return MoraleMath.State.STEADY;
        if (RoutedGroupManager.isGroupRouting(groupId) && !RoutedGroupManager.isVoluntary(groupId)) return MoraleMath.State.ROUTED;
        RegimentState state = REGIMENTS.get(groupId);
        return state == null ? MoraleMath.State.STEADY : state.machine.state();
    }

    /** True while hostiles, contact or recent hostile damage threaten the regiment. */
    public static boolean threatened(UUID groupId) {
        RegimentState state = groupId == null ? null : REGIMENTS.get(groupId);
        return state != null && state.threatened;
    }

    /**
     * Whether a soldier must not stop to eat: he was hurt by an enemy in the last five seconds,
     * has a target, or his regiment is in a combat session or has enemies in threat range.
     * (Native Recruits eats to heal whenever the target is empty, which under archer fire meant
     * lowering the shield and dying.)
     */
    public static boolean inDanger(AbstractRecruitEntity recruit) {
        if (recruit == null) return false;
        if (recruit.getTarget() != null) return true;
        if (recruit.getLastHurtByMob() != null
                && recruit.tickCount - recruit.getLastHurtByMobTimestamp() < RECENT_DAMAGE_TICKS) return true;
        UUID groupId = recruit.getGroup();
        return groupId != null && (COMBAT.containsKey(groupId) || threatened(groupId));
    }

    /** Wavering regiments refuse to start a charge and hold ranks less well. */
    public static boolean isWavering(UUID groupId) { return moraleState(groupId) == MoraleMath.State.WAVERING; }

    /**
     * Local contagion, once per involuntary rout episode: nearby regiments of the same owner or
     * a server-recognized ally (team) within {@link MoraleMath#CONTAGION_RADIUS}, nearest first,
     * at most {@value #MAX_CONTAGION_TARGETS}. A voluntary withdrawal never spreads panic.
     */
    private static void spreadRout(GroupRuntime routed, int episode) {
        double scale = RTSServerConfig.ROUT_CONTAGION_SCALE.get();
        if (scale <= 0.0D || routed.members.isEmpty()) return;
        Vec3 centre = routed.centre();
        AbstractRecruitEntity sample = routed.members.get(0);
        Map<UUID, AbstractRecruitEntity> neighbours = new HashMap<>();
        for (AbstractRecruitEntity nearby : RecruitSpatialIndex.nearby(routed.level, centre, MoraleMath.CONTAGION_RADIUS)) {
            UUID group = nearby.getGroup();
            if (group == null || group.equals(routed.groupId) || !nearby.isAlive() || RoutedGroupManager.isRouting(nearby)) continue;
            boolean friendly = routed.ownerId.equals(nearby.getOwnerUUID())
                    || (nearby.getTeam() != null && nearby.isAlliedTo(sample));
            if (friendly) neighbours.putIfAbsent(group, nearby);
        }
        record Target(UUID group, List<AbstractRecruitEntity> members, double distance) { }
        List<Target> targets = new ArrayList<>();
        for (UUID neighbour : neighbours.keySet()) {
            List<AbstractRecruitEntity> members = RecruitSpatialIndex.group(routed.level, neighbour);
            if (members.isEmpty()) continue;
            targets.add(new Target(neighbour, members, centre(members).distanceTo(centre)));
        }
        targets.sort(Comparator.comparingDouble(Target::distance));
        for (int i = 0; i < Math.min(MAX_CONTAGION_TARGETS, targets.size()); i++) {
            Target target = targets.get(i);
            boolean engaged = target.members().stream().anyMatch(m -> m.getTarget() != null && m.distanceToSqr(m.getTarget()) < 36.0D);
            boolean wavering = isWavering(target.group());
            double shock = MoraleMath.contagion(target.distance(), engaged, wavering, cohesion(target.group())) * scale;
            if (shock > 0.0D) applyShock(routed.level, target.group(), "contagion:" + routed.groupId + ":" + episode, shock);
        }
    }

    // --- per-second sampler: safety, pressure, recovery --------------------------------------

    private static MoraleRecovery.Settings recoverySettings() {
        return new MoraleRecovery.Settings(RTSServerConfig.FIELD_RECOVERY_DELAY_SECONDS.get(),
                RTSServerConfig.FIELD_RECOVERY_CEILING.get(), RTSServerConfig.FIELD_RECOVERY_RATE.get(),
                RTSServerConfig.REST_RECOVERY_CEILING.get(), RTSServerConfig.REST_RECOVERY_RATE.get());
    }

    /**
     * One debounced pass per regiment per second: verified safety, the local pressure sampler
     * and morale recovery. One bounded entity query per regiment.
     */
    private static void sampleSecond(Map<UUID, GroupRuntime> runtime, long now) {
        MoraleRecovery.Settings settings = recoverySettings();
        double threatRadius = RTSServerConfig.THREAT_RADIUS.get();
        for (GroupRuntime group : runtime.values()) {
            if (group.members.isEmpty()) continue;
            RegimentState st = REGIMENTS.computeIfAbsent(group.groupId, id -> new RegimentState());
            Scan scan = scan(group, threatRadius);
            boolean recentDamage = now - st.lastHurtTick < RECENT_DAMAGE_TICKS;
            boolean threatened = scan.hostilesNear > 0 || scan.contacts > 0 || recentDamage;
            st.threatened = threatened;
            st.safe.advance(!threatened, 1.0D);
            if (threatened) {
                BattleRecord record = RTSBattleSavedData.get(group.level).battle(group.groupId);
                if (record != null) record.touch(now);
            }
            samplePressure(group, st, scan, now);
            st.projectileHits = 0;
            if (!threatened) recover(group, st, settings);
        }
    }

    private static final class Scan {
        int hostilesNear;
        int contacts;
        int contactingMembers;
        int flank;
        int rear;
        int mounted;
        double files = 1.0D;
    }

    private static Scan scan(GroupRuntime group, double threatRadius) {
        Scan scan = new Scan();
        Vec3 centre = group.centre();
        AbstractRecruitEntity sample = group.members.get(0);
        Set<LivingEntity> targeted = new HashSet<>();
        double minX = Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (AbstractRecruitEntity member : group.members) {
            LivingEntity target = member.getTarget();
            if (target != null && target.isAlive()) targeted.add(target);
            minX = Math.min(minX, member.getX()); maxX = Math.max(maxX, member.getX());
            minZ = Math.min(minZ, member.getZ()); maxZ = Math.max(maxZ, member.getZ());
        }
        AABB box = new AABB(Math.min(minX - 6.0D, centre.x - threatRadius), centre.y - 8.0D, Math.min(minZ - 6.0D, centre.z - threatRadius),
                Math.max(maxX + 6.0D, centre.x + threatRadius), centre.y + 8.0D, Math.max(maxZ + 6.0D, centre.z + threatRadius));
        if (box.getXsize() > 160.0D || box.getZsize() > 160.0D) box = new AABB(centre, centre).inflate(80.0D, 8.0D, 80.0D);
        List<LivingEntity> nearby = group.level.getEntitiesOfClass(LivingEntity.class, box,
                e -> e.isAlive() && !(e instanceof AbstractRecruitEntity r && group.groupId.equals(r.getGroup())));
        // Formation frame: heading from the formation owner, else toward the threat.
        Float heading = FormationRuntime.formationHeading(group.groupId);
        Vec3 forward = heading == null ? null : new Vec3(-Math.sin(Math.toRadians(heading)), 0.0D, Math.cos(Math.toRadians(heading)));
        double halfWidth = 0.0D, frontAlong = -Double.MAX_VALUE, rearAlong = Double.MAX_VALUE;
        if (forward != null) {
            for (AbstractRecruitEntity member : group.members) {
                double dx = member.getX() - centre.x, dz = member.getZ() - centre.z;
                double along = dx * forward.x + dz * forward.z;
                double lateral = dx * forward.z - dz * forward.x;
                halfWidth = Math.max(halfWidth, Math.abs(lateral));
                frontAlong = Math.max(frontAlong, along);
                rearAlong = Math.min(rearAlong, along);
            }
            scan.files = Math.max(1.0D, 2.0D * halfWidth / DEFAULT_SPACING + 1.0D);
        } else {
            scan.files = Math.max(1.0D, Math.sqrt(group.members.size()));
        }
        int processed = 0;
        double threatSq = threatRadius * threatRadius;
        for (LivingEntity entity : nearby) {
            if (processed++ >= MAX_THREAT_SCAN) break;
            if (!isHostileTo(entity, sample, group, targeted)) continue;
            if (entity.position().distanceToSqr(centre) <= threatSq) scan.hostilesNear++;
            // Contact: within melee reach of any member.
            AbstractRecruitEntity closest = null;
            double best = 9.0D;
            for (AbstractRecruitEntity member : group.members) {
                double d = member.distanceToSqr(entity);
                if (d < best) { best = d; closest = member; }
            }
            if (closest == null) continue;
            scan.contacts++;
            if (entity.getVehicle() instanceof LivingEntity) scan.mounted++;
            if (forward != null) {
                double dx = entity.getX() - centre.x, dz = entity.getZ() - centre.z;
                double along = dx * forward.x + dz * forward.z;
                double lateral = dx * forward.z - dz * forward.x;
                if (along >= frontAlong - 1.0D && Math.abs(lateral) <= halfWidth + 1.5D) continue; // front
                if (Math.abs(lateral) > halfWidth + 0.5D && along > rearAlong) scan.flank++;
                else scan.rear++;
            }
        }
        for (AbstractRecruitEntity member : group.members) {
            LivingEntity target = member.getTarget();
            if (target != null && target.isAlive() && member.distanceToSqr(target) < 20.25D) scan.contactingMembers++;
        }
        return scan;
    }

    /** Hostile to this regiment: monsters, anything targeting it or its owner, anything it fights. */
    private static boolean isHostileTo(LivingEntity entity, AbstractRecruitEntity sample, GroupRuntime group, Set<LivingEntity> targeted) {
        if (entity.getUUID().equals(group.ownerId)) return false;
        if (entity instanceof AbstractRecruitEntity other && group.ownerId.equals(other.getOwnerUUID())) return false;
        if (entity.isAlliedTo(sample)) return false;
        if (targeted.contains(entity)) return true;
        if (entity instanceof Mob mob) {
            LivingEntity target = mob.getTarget();
            if (target != null && (group.ownerId.equals(target.getUUID())
                    || (target instanceof AbstractRecruitEntity r && group.groupId.equals(r.getGroup())))) return true;
        }
        return entity instanceof Enemy;
    }

    private static void samplePressure(GroupRuntime group, RegimentState st, Scan scan, long now) {
        double scale = RTSServerConfig.PRESSURE_SCALE.get();
        int alive = group.members.size();
        if (scale <= 0.0D || alive == 0) { st.pressureRate = 0.0D; st.pressureReasons = 0; return; }
        double isolated = 0.0D;
        MemberCohesion geometry = st.members;
        if (geometry != null && geometry.isolated().length > 0) {
            int count = 0;
            for (boolean b : geometry.isolated()) if (b) count++;
            isolated = count / (double) geometry.isolated().length;
        }
        double contact = Math.min(1.0D, scan.contactingMembers / (double) alive);
        double odds = scan.hostilesNear / (double) alive;
        double flank = Math.min(1.0D, scan.flank / Math.max(4.0D, scan.files));
        double rear = Math.min(1.0D, scan.rear / Math.max(4.0D, scan.files));
        double fire = Math.min(1.0D, st.projectileHits * 4.0D / alive);
        double cavalry = scan.contacts == 0 ? 0.0D : scan.mounted / (double) scan.contacts;
        PressureMath.Result result = PressureMath.evaluate(new PressureMath.Inputs(contact, odds, flank, rear,
                isolated, st.cohesion, group.averageExhaustion(), fire, cavalry));
        st.pressureRate = result.rate() * scale;
        st.pressureReasons = result.reasons();
        st.odds = odds;
        if (st.pressureRate > 0.01D) {
            applyShock(group.level, group.groupId, "pressure:" + group.groupId + ":" + (now / 20L), st.pressureRate);
        }
    }

    /** The only positive morale writer for RTS-managed recruits: verified-safe recovery. */
    private static void recover(GroupRuntime group, RegimentState st, MoraleRecovery.Settings settings) {
        if (RoutedGroupManager.isGroupRouting(group.groupId)) return;
        boolean resting = DrillService.isResting(group.groupId);
        for (AbstractRecruitEntity member : group.members) {
            double gain = MoraleRecovery.recovery(member.getMorale(), st.safe.seconds(), resting, 1.0D, settings);
            if (gain > 0.0D) MoraleAuthority.write(member, (float) (member.getMorale() + gain));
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

    /**
     * Survivors finished their rally: command returns (as Hold), still wavering. Once per rout
     * episode, men below the minimum controllable confidence ({@link MoraleMath#RALLY_FLOOR},
     * rout + 5) are raised to it; never higher, never twice for one episode, so repeated routs
     * cannot farm morale.
     */
    public static void onGroupRallied(ServerLevel level, UUID groupId,
                                      List<AbstractRecruitEntity> members) {
        if (groupId == null || members == null || members.isEmpty()) return;
        CombatState state = COMBAT.get(groupId);
        if (state != null) {
            // routedThisBattle remains latched for the battle record; command returns.
            state.moraleState = MoraleMath.State.WAVERING.wire;
            state.lastCombatTick = level == null ? 0L : level.getGameTime();
            state.lastCount = members.size();
        }
        RegimentState regiment = REGIMENTS.computeIfAbsent(groupId, id -> new RegimentState());
        regiment.machine.rallied();
        regiment.lastRallyReason = "rallied with " + members.size() + " men";
        if (level != null) {
            UUID ownerId = members.get(0).getOwnerUUID();
            BattlefieldReports.critical(level, groupId, ownerId, BattlefieldReports.Critical.RALLIED);
            BattlefieldReports.report(level, groupId, ownerId, BattlefieldReports.Report.RALLIED);
        }
        if (state != null) state.routReported = false;
        BattleRecord record = level == null ? null : RTSBattleSavedData.get(level).battle(groupId);
        boolean floor = record == null || record.claimRallyFloor();
        if (record != null) RTSBattleSavedData.get(level).changed();
        if (!floor) return;
        for (AbstractRecruitEntity recruit : members) {
            if (recruit.getMorale() < MoraleMath.RALLY_FLOOR) MoraleAuthority.write(recruit, MoraleMath.RALLY_FLOOR);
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
                            rout.rallying ? MoraleMath.RALLY_FLOOR : 0.0F,
                            rout.rallying ? MoraleMath.State.RALLYING.wire
                                    : rout.voluntary ? MoraleMath.State.STEADY.wire : MoraleMath.State.ROUTED.wire,
                            (float) cohesion(rout.groupId), 0.0F, -1.0F, 0.0F, Map.of(), 0.0F, 0.0F, 0.0F,
                            Encumbrance.LIGHT, 0.0F, -1.0F,
                            (rout.voluntary ? RegimentOrders.Order.WITHDRAW : RegimentOrders.Order.NONE).ordinal(),
                            ChargeSession.Phase.ENDED.ordinal(), reasons, List.of(),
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
                : regiment != null ? regiment.machine.state().wire : MoraleMath.next(MoraleMath.State.STEADY, morale, false).wire;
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
        if (regiment != null && regiment.pressureRate > 0.01D) {
            int p = regiment.pressureReasons;
            if ((p & PressureMath.REASON_OUTNUMBERED) != 0) reasons |= GroupBattleSnapshot.REASON_OUTNUMBERED;
            if ((p & (PressureMath.REASON_FLANK | PressureMath.REASON_REAR)) != 0) reasons |= GroupBattleSnapshot.REASON_FLANKED;
            if ((p & PressureMath.REASON_UNDER_FIRE) != 0) reasons |= GroupBattleSnapshot.REASON_UNDER_FIRE;
            if ((p & PressureMath.REASON_ISOLATED) != 0) reasons |= GroupBattleSnapshot.REASON_ISOLATED;
        }
        BattleRecord record = RTSBattleSavedData.get(group.level).battle(group.groupId);
        int baseline = record != null ? record.committed() : combat == null ? 0 : combat.baseline;
        Map<Capability, CapabilityValue> capabilities = group.averageCapabilities();
        List<ee.lastpagans.recruitsrtscamera.regiment.modifier.ActiveModifier> modifiers = RegimentModifierService.evaluate(
                new RegimentModifierService.Context(group.level, group.groupId, group.ownerId, group.members, capabilities));
        return new GroupBattleSnapshot(persistentCount, baseline,
                (combat != null && combat.routedThisBattle) || (record != null && record.routed()), morale, moraleState, (float) cohesion, exhaustion,
                ammoPerShooter, group.members.isEmpty() ? 0.0F : (float) group.shooters / group.members.size(),
                capabilities, group.averageWeight(), group.averageCapacity(), (float) pooledRatio,
                Encumbrance.of(pooledRatio), group.averageFood(), group.averageExperience(),
                RegimentOrderRegistry.order(group.groupId).ordinal(), ChargeManager.phase(group.groupId).ordinal(),
                reasons, modifiers, OfficerService.view(group.level, group.groupId, group.ownerId),
                ee.lastpagans.recruitsrtscamera.formation.SpecializedFormations.mask(group.level, group.groupId, group.members));
    }

    private static void touchCombat(ServerLevel level, AbstractRecruitEntity recruit, long now) {
        UUID groupId = recruit.getGroup();
        if (groupId == null) return;
        CombatState state = COMBAT.get(groupId);
        if (state == null) {
            BattleRecord record = battle(level, groupId, now);
            int committed = record == null ? Math.max(1, liveCount(level, groupId)) : record.committed();
            COMBAT.put(groupId, new CombatState(recruit.getOwnerUUID(), committed, committed, now));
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
        ServerThreadGate.defer(level, () -> {
            for (AbstractRecruitEntity recruit : RecruitSpatialIndex.group(level, groupId)) {
                if (recruit.isAlive() && groupId.equals(recruit.getGroup())) {
                    MoraleAuthority.write(recruit, recruit.getMorale() + delta);
                }
            }
        });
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

    /** Officer reports and the officer's own withdrawal decision for one sampled regiment. */
    private static void officerReports(GroupRuntime group, RegimentState regiment, CombatState combat,
                                       BattleRecord record, int moraleState, long now) {
        if (moraleState == MoraleMath.State.WAVERING.wire && regiment.lastReportedState != moraleState
                && !RoutedGroupManager.isGroupRouting(group.groupId)) {
            BattlefieldReports.report(group.level, group.groupId, group.ownerId, BattlefieldReports.Report.WAVERING);
        }
        regiment.lastReportedState = moraleState;
        boolean flanked = regiment.pressureRate > 0.01D
                && (regiment.pressureReasons & (PressureMath.REASON_FLANK | PressureMath.REASON_REAR)) != 0;
        if (flanked && !regiment.flankReported) {
            regiment.flankReported = BattlefieldReports.report(group.level, group.groupId, group.ownerId,
                    BattlefieldReports.Report.OUTFLANKED) || regiment.flankReported;
        } else if (!flanked) {
            regiment.flankReported = false;
        }
        if (record != null && group.shooters > 0 && group.shooters * 2 >= group.members.size()
                && group.shooterAmmo <= (long) group.shooters * 4L && regiment.ammoReportedBattle != record.battleId) {
            regiment.ammoReportedBattle = record.battleId;
            BattlefieldReports.report(group.level, group.groupId, group.ownerId, BattlefieldReports.Report.AMMO_LOW);
        }
        evaluateOfficerWithdrawal(group, regiment, record, moraleState, now);
    }

    private static ee.lastpagans.recruitsrtscamera.regiment.OfficerWithdrawalRules.Settings withdrawalSettings() {
        return new ee.lastpagans.recruitsrtscamera.regiment.OfficerWithdrawalRules.Settings(
                RTSServerConfig.OFFICER_WITHDRAWAL_ENABLED.get(), RTSServerConfig.OFFICER_WITHDRAWAL_MORALE_BAND.get(),
                RTSServerConfig.OFFICER_WITHDRAWAL_CONFIRM_SECONDS.get(), RTSServerConfig.OFFICER_WITHDRAWAL_MIN_LOSS_FRACTION.get());
    }

    private static ee.lastpagans.recruitsrtscamera.regiment.OfficerWithdrawalRules.Inputs withdrawalInputs(
            GroupRuntime group, RegimentState regiment, BattleRecord record, int moraleState, long now) {
        int p = regiment.pressureRate > 0.01D ? regiment.pressureReasons : 0;
        boolean flank = (p & PressureMath.REASON_FLANK) != 0;
        boolean rear = (p & PressureMath.REASON_REAR) != 0;
        boolean escaping = RoutedGroupManager.isGroupRouting(group.groupId) || moraleState == MoraleMath.State.RALLYING.wire
                || moraleState == MoraleMath.State.ROUTED.wire;
        return new ee.lastpagans.recruitsrtscamera.regiment.OfficerWithdrawalRules.Inputs(
                record != null, record != null && regiment.officerWithdrawBattle == record.battleId,
                OfficerService.officer(group.level, group.groupId, group.ownerId) != null, escaping,
                moraleState == MoraleMath.State.WAVERING.wire, averageMorale(group.members), MoraleMath.routThreshold(archerMajorityInMelee(group)),
                regiment.pressureRate, record == null ? 0.0D : record.lossFraction(),
                (now - regiment.lastLossTick) / 20.0D, regiment.cohesion,
                (p & PressureMath.REASON_OUTNUMBERED) != 0, flank || rear, flank && rear);
    }

    /**
     * The rare autonomous withdrawal: every condition continuously for the confirmation window,
     * a "cannot hold" warning first, then the existing withdrawal pipeline. Once per battle.
     */
    private static void evaluateOfficerWithdrawal(GroupRuntime group, RegimentState regiment, BattleRecord record,
                                                  int moraleState, long now) {
        var settings = withdrawalSettings();
        var check = ee.lastpagans.recruitsrtscamera.regiment.OfficerWithdrawalRules.evaluate(
                withdrawalInputs(group, regiment, record, moraleState, now), settings);
        var event = regiment.withdrawal.sample(check, SAMPLE_INTERVAL / 20.0D, settings);
        if (event == ee.lastpagans.recruitsrtscamera.regiment.OfficerWithdrawalRules.Tracker.Event.WARN) {
            BattlefieldReports.report(group.level, group.groupId, group.ownerId, BattlefieldReports.Report.CANNOT_HOLD);
        } else if (event == ee.lastpagans.recruitsrtscamera.regiment.OfficerWithdrawalRules.Tracker.Event.WITHDRAW && record != null) {
            regiment.officerWithdrawBattle = record.battleId;
            RoutedGroupManager.begin(group.level, group.groupId, group.ownerId, group.members, true,
                    RoutedGroupManager.Origin.OFFICER_INITIATIVE);
            BattlefieldReports.critical(group.level, group.groupId, group.ownerId, BattlefieldReports.Critical.WITHDRAWING);
            BattlefieldReports.report(group.level, group.groupId, group.ownerId, BattlefieldReports.Report.WITHDRAWING);
        }
    }

    /** Debug line for {@code /rtsofficer withdrawal}: the first failing condition and progress. */
    public static String withdrawalDiagnostics(UUID groupId) {
        RegimentState regiment = groupId == null ? null : REGIMENTS.get(groupId);
        if (regiment == null) return "No sampled state for that regiment yet.";
        var tracker = regiment.withdrawal;
        return "officer withdrawal: " + tracker.last().name() + " (" + tracker.last().description + ")"
                + String.format(java.util.Locale.ROOT, " · held %.0fs/%ds", tracker.heldSeconds(),
                RTSServerConfig.OFFICER_WITHDRAWAL_CONFIRM_SECONDS.get())
                + (regiment.officerWithdrawBattle >= 0 ? " · used in battle " + regiment.officerWithdrawBattle : "");
    }

    /** Hostile regiments in contact with a regiment that just broke get their officer's report. */
    private static void reportBrokenLine(GroupRuntime routed) {
        Vec3 centre = routed.centre();
        Set<UUID> reported = new HashSet<>();
        for (AbstractRecruitEntity other : RecruitSpatialIndex.nearby(routed.level, centre, 20.0D)) {
            UUID otherGroup = other.getGroup();
            UUID otherOwner = other.getOwnerUUID();
            if (otherGroup == null || otherOwner == null || otherOwner.equals(routed.ownerId) || !other.isAlive()) continue;
            if (routed.members.isEmpty() || routed.members.get(0).isAlliedTo(other)) continue;
            if (!reported.add(otherGroup) || reported.size() > 3) continue;
            RegimentState state = REGIMENTS.get(otherGroup);
            if (state == null || routed.level.getGameTime() - state.lastContactTick > RECENT_DAMAGE_TICKS) continue;
            BattlefieldReports.report(routed.level, otherGroup, otherOwner, BattlefieldReports.Report.BROKE_LINES);
        }
    }

    /**
     * Destruction is confirmed only from verified deaths: every member the native group still
     * lists is dead in this battle's record (or is the man who just died). A regiment that is
     * unloaded, transferred or disbanded is never reported destroyed.
     */
    private static void confirmDestroyed(ServerLevel level, AbstractRecruitEntity dead, UUID groupId) {
        UUID ownerId = dead.getOwnerUUID();
        BattleRecord record = RTSBattleSavedData.get(level).battle(groupId);
        if (record == null || ownerId == null) return;
        for (AbstractRecruitEntity member : RecruitSpatialIndex.group(level, groupId)) {
            if (member != dead && member.isAlive() && !member.isRemoved()) return;
        }
        var group = ee.lastpagans.recruitsrtscamera.command.GroupLookup.find(level, groupId);
        if (group == null || !ownerId.equals(group.getPlayerUUID())) return;
        Set<UUID> fallen = new HashSet<>(record.dead());
        fallen.add(dead.getUUID());
        if (group.members != null) {
            for (UUID member : group.members) if (!fallen.contains(member)) return;
        }
        RegimentState regiment = REGIMENTS.computeIfAbsent(groupId, id -> new RegimentState());
        if (regiment.destroyedReported == record.battleId) return;
        regiment.destroyedReported = record.battleId;
        BattlefieldReports.critical(level, ownerId, dead.position(), BattlefieldReports.Critical.DESTROYED,
                ee.lastpagans.recruitsrtscamera.command.GroupLookup.name(group));
    }

    public static void clearPlayer(UUID playerId) {
        if (playerId == null) return;
        // Nothing player-keyed remains here (the advisor cooldowns were removed in 0.30).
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
        RTSBattleSavedData.forget();
        tickCounter = 0;
    }

    /** Persistent-per-session regiment conditions (runtime cache; rebuilt after restart). */
    private static final class RegimentState {
        double cohesion = 1.0D;
        int reasons;
        double resolve = 35.0D;
        double discipline = 30.0D;
        long lastLossTick = Long.MIN_VALUE / 4;
        int lastReportedState = -1;
        boolean flankReported;
        long ammoReportedBattle = -1L;
        long officerWithdrawBattle = -1L;
        long destroyedReported = -1L;
        final ee.lastpagans.recruitsrtscamera.regiment.OfficerWithdrawalRules.Tracker withdrawal =
                new ee.lastpagans.recruitsrtscamera.regiment.OfficerWithdrawalRules.Tracker();
        final MoraleMath.StateMachine machine = new MoraleMath.StateMachine();
        final MoraleRecovery.SafeWindow safe = new MoraleRecovery.SafeWindow();
        boolean threatened;
        long lastHurtTick = Long.MIN_VALUE / 4;
        long lastContactTick = Long.MIN_VALUE / 4;
        int projectileHits;
        double pressureRate;
        int pressureReasons;
        double odds;
        int contagionEpisode = -1;
        String lastRoutReason;
        String lastRallyReason;
        MemberCohesion members;
    }

    /** Calibration diagnostics for administrators: one regiment's live morale picture. */
    public record Diagnostics(String state, double morale, double cohesion, double safeSeconds, boolean threatened,
                              double pressureRate, int pressureReasons, double odds, int committed, int losses,
                              double casualtyCredited, int routEpisodes, String routReason, String rallyReason,
                              List<MoraleShockService.ShockRecord> shocks) { }

    public static Diagnostics diagnostics(ServerLevel level, UUID groupId) {
        RegimentState st = REGIMENTS.get(groupId);
        BattleRecord record = RTSBattleSavedData.get(level).battle(groupId);
        List<AbstractRecruitEntity> members = RecruitSpatialIndex.group(level, groupId);
        return new Diagnostics(moraleState(groupId).name(), averageMorale(members), st == null ? 1.0D : st.cohesion,
                st == null ? 0.0D : st.safe.seconds(), st != null && st.threatened,
                st == null ? 0.0D : st.pressureRate, st == null ? 0 : st.pressureReasons, st == null ? 0.0D : st.odds,
                record == null ? 0 : record.committed(), record == null ? 0 : record.losses(),
                record == null ? 0.0D : record.credited(), record == null ? 0 : record.routEpisodes(),
                st == null ? null : st.lastRoutReason, st == null ? null : st.lastRallyReason, SHOCKS.history(groupId));
    }

    /** Administrator test hook: set one soldier's exhaustion through the exhaustion owner. */
    public static void setExhaustion(AbstractRecruitEntity recruit, double value) {
        if (recruit != null && recruit.isAlive()) storeFatigue(recruit, value);
    }

    /** Administrator test hook: set one soldier's morale through the morale authority. */
    public static void setMorale(AbstractRecruitEntity recruit, double value) {
        if (recruit != null && recruit.isAlive()) MoraleAuthority.write(recruit, (float) value);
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
                double[] t = totals.computeIfAbsent(entry.getKey(), ignored -> new double[6]);
                t[0] += v.base(); t[1] += v.training(); t[2] += v.equipment(); t[3] += v.condition(); t[4] += v.value();
                t[5] += v.command();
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
                result.put(capability, new CapabilityValue(capability, true, t[0] / n, t[1] / n, t[2] / n, t[5] / n,
                        t[3] / n, t[4] / n));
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
        /** One critical "broken" event per rout episode of this combat session. */
        boolean routReported;

        CombatState(UUID ownerId, int baseline, int lastCount, long lastCombatTick) {
            this.ownerId = ownerId;
            this.baseline = baseline;
            this.lastCount = lastCount;
            this.lastCombatTick = lastCombatTick;
            this.started = lastCombatTick;
        }
    }
}
