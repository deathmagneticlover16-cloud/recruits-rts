package ee.lastpagans.recruitsrtscamera.battle;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.entities.IRangedRecruit;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.combat.TacticalCombatManager;
import ee.lastpagans.recruitsrtscamera.compat.TroopEquipmentCompat;
import ee.lastpagans.recruitsrtscamera.config.RTSServerConfig;
import ee.lastpagans.recruitsrtscamera.regiment.Capability;
import ee.lastpagans.recruitsrtscamera.regiment.ChargeImpact;
import ee.lastpagans.recruitsrtscamera.regiment.ChargeSession;
import ee.lastpagans.recruitsrtscamera.regiment.RegimentOrders;
import ee.lastpagans.recruitsrtscamera.runtime.RecruitRuntimeRegistry;
import ee.lastpagans.recruitsrtscamera.runtime.RecruitSpatialIndex;
import ee.lastpagans.recruitsrtscamera.troops.RTSModifierIds;
import ee.lastpagans.recruitsrtscamera.troops.TroopStatService;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Single owner of charge sessions for foot and mounted regiments.
 *
 * <p>Lifecycle (see {@link ChargeSession}): preparation, acceleration from measured momentum,
 * contact (impact and grouped shock resolved once per victim regiment), recovery, then a
 * cooldown so re-issuing Charge cannot farm repeated impacts. Movement and pathing remain with
 * the attack/formation executors; this class supplies the speed factor they apply and resolves
 * contacts through {@link ChargeImpact}. It replaces the former chargeUntil timer, the
 * TacticalCombatManager charge damage multiplier and the cavalry flat melee edge.</p>
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ChargeManager {
    /** Provisional: maximum extra foot pace from full charge momentum. */
    private static final double FOOT_CHARGE_SPEED = 0.20D;
    /** Provisional: maximum extra mounted pace from full charge momentum. */
    private static final double MOUNTED_CHARGE_SPEED = 0.25D;
    /** Foot full pace in blocks/tick at Mobility 100 (native recruit walking speed). */
    private static final double FOOT_FULL_PACE = 0.20D;

    private static final Map<UUID, Runtime> SESSIONS = new ConcurrentHashMap<>();
    private static final AtomicLong IDS = new AtomicLong(1L);

    private ChargeManager() { }

    private static final class Runtime {
        final ChargeSession session;
        final UUID targetGroup;
        final UUID targetEntity;
        final boolean mounted;
        Vec3 lastCentre;
        double lastDistance = Double.NaN;
        final Map<UUID, Double> contactMomentum = new HashMap<>();
        final Set<UUID> struck = new HashSet<>();
        /** One bounded contact episode per defending regiment. */
        final Map<UUID, ee.lastpagans.recruitsrtscamera.regiment.ChargeContactEpisode> episodes = new HashMap<>();
        boolean failedContact;

        Runtime(ChargeSession session, UUID targetGroup, UUID targetEntity, boolean mounted) {
            this.session = session;
            this.targetGroup = targetGroup;
            this.targetEntity = targetEntity;
            this.mounted = mounted;
        }
    }

    public static boolean mayCharge(UUID groupId) {
        Runtime runtime = groupId == null ? null : SESSIONS.get(groupId);
        long now = now();
        return ChargeSession.mayStart(runtime == null ? null : runtime.session, now);
    }

    /** Begin a session against an enemy regiment or a single entity. */
    public static synchronized boolean start(ServerLevel level, UUID groupId, UUID targetGroup, UUID targetEntity, boolean mounted) {
        if (groupId == null || (targetGroup == null && targetEntity == null)) return false;
        long now = level.getGameTime();
        Runtime previous = SESSIONS.get(groupId);
        if (!ChargeSession.mayStart(previous == null ? null : previous.session, now)) return false;
        UUID target = targetGroup != null ? targetGroup : targetEntity;
        SESSIONS.put(groupId, new Runtime(new ChargeSession(IDS.getAndIncrement(), groupId, target, now),
                targetGroup, targetEntity, mounted));
        return true;
    }

    public static void replaced(UUID groupId) {
        end(groupId, ChargeSession.EndReason.REPLACED, now());
    }

    public static synchronized void end(UUID groupId, ChargeSession.EndReason reason, long now) {
        Runtime runtime = groupId == null ? null : SESSIONS.get(groupId);
        if (runtime != null) runtime.session.end(reason, now);
    }

    public static ChargeSession.Phase phase(UUID groupId) {
        Runtime runtime = groupId == null ? null : SESSIONS.get(groupId);
        return runtime == null ? ChargeSession.Phase.ENDED : runtime.session.phase();
    }

    public static boolean isCharging(UUID groupId) {
        Runtime runtime = groupId == null ? null : SESSIONS.get(groupId);
        return runtime != null && runtime.session.active() && runtime.session.phase() != ChargeSession.Phase.RECOVERY;
    }

    public static boolean failedRecently(UUID groupId) {
        Runtime runtime = groupId == null ? null : SESSIONS.get(groupId);
        return runtime != null && runtime.failedContact && now() - runtime.session.startedAt() < 400L;
    }

    /**
     * Movement multiplier for a charging soldier (or their mount). 1 outside acceleration: no
     * charge speed after contact, during recovery or without a session.
     */
    public static double speedFactor(AbstractRecruitEntity recruit) {
        Runtime runtime = recruit == null || recruit.getGroup() == null ? null : SESSIONS.get(recruit.getGroup());
        if (runtime == null || runtime.session.phase() != ChargeSession.Phase.ACCELERATING) return 1.0D;
        double momentum = runtime.session.momentum();
        return 1.0D + (runtime.mounted ? MOUNTED_CHARGE_SPEED : FOOT_CHARGE_SPEED) * (0.25D + 0.75D * momentum);
    }

    /** Foot-only attribute application, called by TacticalCombatManager's per-soldier mode pass. */
    public static void applyFootSpeed(AbstractRecruitEntity recruit) {
        AttributeInstance speed = recruit.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) return;
        double amount = recruit.getVehicle() == null && !TacticalCombatManager.ranged(recruit)
                ? speedFactor(recruit) - 1.0D : 0.0D;
        AttributeModifier old = speed.getModifier(RTSModifierIds.CHARGE_SPEED);
        if (amount <= 1.0E-4D) {
            if (old != null) speed.removeModifier(RTSModifierIds.CHARGE_SPEED);
            return;
        }
        if (old != null && Math.abs(old.getAmount() - amount) < 0.002D) return;
        if (old != null) speed.removeModifier(RTSModifierIds.CHARGE_SPEED);
        speed.addTransientModifier(new AttributeModifier(RTSModifierIds.CHARGE_SPEED,
                "RTS charge acceleration", amount, AttributeModifier.Operation.MULTIPLY_TOTAL));
    }

    /** Advance one regiment's session from the battle sampler (server thread, every few ticks). */
    static synchronized void sample(ServerLevel level, UUID groupId, List<AbstractRecruitEntity> members,
                       double cohesion, double exhaustion, double mobility, int ticks) {
        Runtime runtime = SESSIONS.get(groupId);
        if (runtime == null || !runtime.session.active() || members.isEmpty()) return;
        long now = level.getGameTime();
        Vec3 centre = centre(members);
        Vec3 targetCentre = null;
        List<? extends LivingEntity> targets = List.of();
        if (runtime.targetGroup != null) {
            targets = RecruitSpatialIndex.group(level, runtime.targetGroup).stream()
                    .filter(LivingEntity::isAlive).toList();
            if (!targets.isEmpty()) targetCentre = centre(targets);
        } else if (level.getEntity(runtime.targetEntity) instanceof LivingEntity single && single.isAlive()) {
            targets = List.of(single);
            targetCentre = single.position();
        }
        boolean valid = targetCentre != null && centre.distanceToSqr(targetCentre) < 160.0D * 160.0D;
        double gap = Double.MAX_VALUE;
        double closing = 0.0D;
        double alignment = 0.0D;
        if (valid) {
            AbstractRecruitEntity lead = null;
            double best = Double.MAX_VALUE;
            for (AbstractRecruitEntity member : members) {
                double d = member.position().distanceToSqr(targetCentre);
                if (d < best) { best = d; lead = member; }
            }
            for (LivingEntity target : targets) {
                gap = Math.min(gap, Math.sqrt(target.distanceToSqr(lead)) - 0.5D * (target.getBbWidth() + lead.getBbWidth()));
            }
            double distance = centre.distanceTo(targetCentre);
            if (!Double.isNaN(runtime.lastDistance)) closing = (runtime.lastDistance - distance) / Math.max(1, ticks);
            if (runtime.lastCentre != null) {
                Vec3 motion = centre.subtract(runtime.lastCentre).multiply(1.0D, 0.0D, 1.0D);
                Vec3 toward = targetCentre.subtract(centre).multiply(1.0D, 0.0D, 1.0D);
                if (motion.lengthSqr() > 1.0E-6D && toward.lengthSqr() > 1.0E-6D) {
                    alignment = motion.normalize().dot(toward.normalize());
                }
            }
            runtime.lastDistance = distance;
            runtime.lastCentre = centre;
        }
        double fullSpeed = runtime.mounted
                ? RTSServerConfig.CAVALRY_FULL_CHARGE_SPEED.get() * 0.8D
                : FOOT_FULL_PACE * Math.max(0.3D, mobility / 100.0D);
        ChargeSession.Phase before = runtime.session.phase();
        runtime.session.tick(new ChargeSession.Sample(valid, cohesion, gap, closing, alignment, exhaustion, fullSpeed),
                ticks, now);
        if (before != ChargeSession.Phase.ENDED && !runtime.session.active()) {
            // A completed charge leaves the regiment fighting what it hit, or holding if the
            // target is gone; it never silently reverts to a pre-charge order.
            RegimentOrderRegistry.record(groupId, RegimentOrders.afterCharge(valid));
        }
    }

    /**
     * Resolve the charge component of one melee contact. Returns the bonus damage to add to the
     * ordinary hit (0 when this contact carries no charge). Grouped shock and attacker
     * consequences are applied here, once.
     *
     * @param approach the striker's own measured approach quality (rider momentum for horsemen,
     *                 1 for foot soldiers, whose regiment momentum is measured by the session)
     */
    public static synchronized double resolveContact(AbstractRecruitEntity attacker, AbstractRecruitEntity victim,
                                                     double approach, double weaponDamage) {
        // Hurt events can arrive from worker-thread entity ticks; sessions are guarded by this
        // class lock, and every cross-entity side effect below is deferred to the server thread.
        if (!(attacker.level() instanceof ServerLevel level) || attacker.getGroup() == null) return 0.0D;
        boolean mounted = attacker.getVehicle() instanceof LivingEntity;
        Runtime runtime = SESSIONS.get(attacker.getGroup());
        UUID victimGroup = victim.getGroup();
        double momentum;
        if (runtime != null && runtime.session.active()
                && runtime.session.phase() != ChargeSession.Phase.RECOVERY) {
            if (!runtime.struck.add(attacker.getUUID()) && !mounted) return 0.0D; // one charge blow per man
            UUID key = victimGroup != null ? victimGroup : victim.getUUID();
            Double contact = runtime.contactMomentum.get(key);
            if (contact == null) {
                contact = runtime.session.consumeImpact();
                runtime.contactMomentum.put(key, contact);
            }
            momentum = contact;
        } else if (mounted) {
            // Unordered mounted contact still has real physical momentum (bonus damage), but no
            // coordinated regimental impact: it never produces a regiment shock (see below).
            momentum = 0.6D;
        } else {
            return 0.0D;
        }
        if (momentum <= 0.01D || approach <= 0.01D) return 0.0D;

        double cohesion = BattleMechanicsManager.cohesion(attacker.getGroup());
        double exhaustion = attacker.getPersistentData().getDouble(BattleMechanicsManager.FATIGUE_KEY);
        ChargeImpact.Attack attack = new ChargeImpact.Attack(momentum, approach,
                TroopStatService.capability(attacker, Capability.CHARGE_BONUS), cohesion, exhaustion, mounted);
        boolean flank = TacticalCombatManager.rearImpact(attacker, victim) || sideImpact(attacker, victim);
        double defenderCohesion = victimGroup == null ? 0.5D : BattleMechanicsManager.cohesion(victimGroup);
        double ownBrace = brace(victim, attacker, defenderCohesion);
        double support = flank || ownBrace <= 0.0D ? 0.0D : spearSupport(victim, attacker);
        ChargeImpact.Defence defence = new ChargeImpact.Defence(ChargeImpact.supportedBrace(ownBrace, support),
                defenderCohesion, flank);
        boolean rangedVictim = victim instanceof IRangedRecruit && victim.getVehicle() == null;
        double impactScale = mounted ? RTSServerConfig.CAVALRY_CHARGE_DAMAGE.get() : RTSServerConfig.FOOT_CHARGE_DAMAGE.get();
        ChargeImpact.Result result = ChargeImpact.resolve(attack, defence, support, impactScale, weaponDamage);

        // Regiment shock only from an ordered charge, through one bounded contact episode per
        // defending regiment: distinct strikers and the frontage they reach publish increments
        // toward one regiment-scale budget. A lone rider cannot break a regiment.
        if (runtime != null && victimGroup != null && result.shock() > 0.0D) {
            double configured = mounted
                    ? (rangedVictim ? RTSServerConfig.CAVALRY_RANGED_SHOCK.get() : RTSServerConfig.CAVALRY_MELEE_SHOCK.get())
                    : RTSServerConfig.FOOT_CHARGE_SHOCK.get();
            long now = level.getGameTime();
            ee.lastpagans.recruitsrtscamera.regiment.ChargeContactEpisode episode = runtime.episodes.get(victimGroup);
            if (episode == null && runtime.episodes.size() < 16) {
                episode = new ee.lastpagans.recruitsrtscamera.regiment.ChargeContactEpisode(now,
                        RecruitSpatialIndex.group(level, attacker.getGroup()).size(),
                        RecruitSpatialIndex.group(level, victimGroup).size());
                runtime.episodes.put(victimGroup, episode);
            }
            double increment = episode == null ? 0.0D
                    : episode.contact(attacker.getUUID(), victim.getUUID(), result.shock() / 12.0D * configured, now);
            if (increment > 0.0D) {
                BattleMechanicsManager.applyShock(level, victimGroup,
                        "charge:" + runtime.session.id() + ":" + victimGroup + ":" + episode.increments(), increment);
                // A successful impact breaks the struck regiment's order in proportion.
                BattleMechanicsManager.disruptCohesion(victimGroup, Math.min(0.35D, result.shock() / 40.0D)
                        * Math.min(1.0D, increment / Math.max(0.5D, episode.budget())));
            }
        }
        if (runtime != null && runtime.contactMomentum.size() == 1 && runtime.session.impacts() == 1) {
            // First regimental contact: a braced front strips the charge's remaining momentum.
            runtime.session.loseMomentum(result.attackerMomentumLoss());
            if (result.attackerCohesionLoss() > 0.0D) {
                runtime.failedContact = true;
                BattleMechanicsManager.disruptCohesion(attacker.getGroup(), result.attackerCohesionLoss());
            }
        }
        if (result.attackerExhaustion() > 0.0D) BattleMechanicsManager.addExhaustion(attacker, result.attackerExhaustion());
        return result.bonusDamage();
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onFootContact(LivingHurtEvent event) {
        if (!(event.getEntity().level() instanceof ServerLevel) || event.getAmount() <= 0.0F
                || !(event.getSource().getEntity() instanceof AbstractRecruitEntity attacker)
                || event.getSource().getDirectEntity() != attacker || attacker.getVehicle() != null
                || attacker.getGroup() == null || !SESSIONS.containsKey(attacker.getGroup())
                || TacticalCombatManager.ranged(attacker) || RoutedGroupManager.isRouting(attacker)
                || !(event.getEntity() instanceof AbstractRecruitEntity victim) || attacker.isAlliedTo(victim)) return;
        double weapon = Math.max(1.0D, TroopEquipmentCompat.meleeDamage(
                TroopEquipmentCompat.equippedCombatWeapon(attacker), attacker.getAttributeValue(Attributes.ATTACK_DAMAGE)));
        double bonus = resolveContact(attacker, victim, 1.0D, weapon);
        if (bonus > 0.0D) event.setAmount(event.getAmount() + (float) bonus);
    }

    /** Defender readiness from geometry and equipment; no formation name grants it. */
    public static double brace(AbstractRecruitEntity victim, LivingEntity attacker, double cohesion) {
        if (victim.getVehicle() != null) return 0.0D;
        Vec3 velocity = RecruitRuntimeRegistry.brain(victim).desiredVelocity();
        double moving = velocity == null ? victim.getDeltaMovement().horizontalDistance()
                : Math.max(velocity.horizontalDistance(), victim.getDeltaMovement().horizontalDistance());
        double stationary = Math.max(0.0D, 1.0D - moving / 0.12D);
        Vec3 toward = attacker.position().subtract(victim.position()).multiply(1.0D, 0.0D, 1.0D);
        double facing = 0.0D;
        if (toward.lengthSqr() > 1.0E-6D) {
            double yaw = Math.toRadians(victim.getYRot());
            facing = new Vec3(-Math.sin(yaw), 0.0D, Math.cos(yaw)).dot(toward.normalize());
        }
        return ChargeImpact.brace(stationary, facing, braceEquipment(victim) ? 1.0D : 0.0D, cohesion);
    }

    /**
     * Supporting polearms beside and behind a braced defender: same regiment, on foot, standing
     * still and facing the same way, within reach. Three spears (a hedge) or four long pikes from
     * the deeper ranks of a pike block are full support. Pure geometry and real equipment: a
     * formation name anywhere else on the field gives nothing, and no reach or attack is added.
     */
    static double spearSupport(AbstractRecruitEntity victim, LivingEntity attacker) {
        if (victim.getGroup() == null) return 0.0D;
        boolean pike = ee.lastpagans.recruitsrtscamera.formation.SpecializedFormations.carriesPike(victim);
        if (!pike && !ee.lastpagans.recruitsrtscamera.formation.SpecializedFormations.carriesSpear(victim)) return 0.0D;
        double reach = pike ? 3.4D : 2.6D;
        int full = pike ? 4 : 3;
        Vec3 toward = attacker.position().subtract(victim.position()).multiply(1.0D, 0.0D, 1.0D);
        if (toward.lengthSqr() < 1.0E-6D) return 0.0D;
        Vec3 front = toward.normalize();
        int supporters = 0;
        for (AbstractRecruitEntity other : RecruitSpatialIndex.nearbyGroup(victim, reach)) {
            if (other == victim || !other.isAlive() || other.getVehicle() != null) continue;
            Vec3 offset = other.position().subtract(victim.position()).multiply(1.0D, 0.0D, 1.0D);
            double ahead = offset.dot(front);
            if (offset.lengthSqr() > reach * reach || ahead > 0.4D) continue;
            boolean polearm = pike ? ee.lastpagans.recruitsrtscamera.formation.SpecializedFormations.carriesPike(other)
                    : ee.lastpagans.recruitsrtscamera.formation.SpecializedFormations.carriesSpear(other)
                    || ee.lastpagans.recruitsrtscamera.formation.SpecializedFormations.carriesPike(other);
            if (!polearm) continue;
            double moving = other.getDeltaMovement().horizontalDistance();
            if (moving > 0.08D) continue;
            double yaw = Math.toRadians(other.getYRot());
            if (new Vec3(-Math.sin(yaw), 0.0D, Math.cos(yaw)).dot(front) < 0.5D) continue;
            if (++supporters >= full) break;
        }
        return supporters / (double) full;
    }

    private static boolean braceEquipment(AbstractRecruitEntity recruit) {
        if (recruit.getOffhandItem().getItem() instanceof ShieldItem) return true;
        ItemStack weapon = TroopEquipmentCompat.equippedCombatWeapon(recruit);
        if (weapon.isEmpty()) return false;
        ee.lastpagans.recruitsrtscamera.regiment.subtype.WeaponClass kind =
                ee.lastpagans.recruitsrtscamera.regiment.subtype.WeaponClassifier.classify(weapon).weapon();
        return kind == ee.lastpagans.recruitsrtscamera.regiment.subtype.WeaponClass.SPEAR
                || kind == ee.lastpagans.recruitsrtscamera.regiment.subtype.WeaponClass.PIKE
                || kind == ee.lastpagans.recruitsrtscamera.regiment.subtype.WeaponClass.HALBERD
                || kind == ee.lastpagans.recruitsrtscamera.regiment.subtype.WeaponClass.LANCE;
    }

    private static boolean sideImpact(LivingEntity attacker, LivingEntity victim) {
        Vec3 toward = attacker.position().subtract(victim.position()).multiply(1.0D, 0.0D, 1.0D);
        if (toward.lengthSqr() < 1.0E-6D) return false;
        double yaw = Math.toRadians(victim.getYRot());
        return Math.abs(new Vec3(-Math.sin(yaw), 0.0D, Math.cos(yaw)).dot(toward.normalize())) < 0.30D;
    }

    private static Vec3 centre(List<? extends Entity> entities) {
        double x = 0.0D, y = 0.0D, z = 0.0D;
        for (Entity entity : entities) { x += entity.getX(); y += entity.getY(); z += entity.getZ(); }
        int n = Math.max(1, entities.size());
        return new Vec3(x / n, y / n, z / n);
    }

    static synchronized void retain(Set<UUID> liveGroups, long now) {
        SESSIONS.entrySet().removeIf(entry -> {
            ChargeSession session = entry.getValue().session;
            if (!liveGroups.contains(entry.getKey()) && session.active()) session.end(ChargeSession.EndReason.TARGET_LOST, now);
            return !session.active() && now - session.endedAt() > ChargeSession.RECHARGE_COOLDOWN_TICKS;
        });
    }

    private static long now() {
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        return server == null ? 0L : server.overworld().getGameTime();
    }

    @SubscribeEvent
    public static void onStop(ServerStoppedEvent event) {
        SESSIONS.clear();
    }
}
