package ee.lastpagans.recruitsrtscamera.troops;

import java.util.concurrent.ConcurrentHashMap;
import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.entities.BowmanEntity;
import com.talhanation.recruits.entities.CrossBowmanEntity;
import com.talhanation.recruits.entities.NomadEntity;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.compat.TroopEquipmentCompat;
import ee.lastpagans.recruitsrtscamera.combat.RangedWeaponEligibility;
import ee.lastpagans.recruitsrtscamera.combat.ThrowableWeaponManager;
import ee.lastpagans.recruitsrtscamera.config.RTSServerConfig;
import ee.lastpagans.recruitsrtscamera.registry.RTSTags;
import ee.lastpagans.recruitsrtscamera.regiment.Capability;
import ee.lastpagans.recruitsrtscamera.regiment.CapabilityMath;
import ee.lastpagans.recruitsrtscamera.regiment.CapabilityValue;
import ee.lastpagans.recruitsrtscamera.regiment.Encumbrance;
import ee.lastpagans.recruitsrtscamera.regiment.TrainingMath;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PotionItem;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.UUID;

/**
 * Server-authoritative soldier capabilities and full-inventory encumbrance.
 *
 * <p>Owns: the per-soldier capability sample (through {@link CapabilityMath}, the single
 * pipeline), the encumbrance speed modifier, the melee hit roll and missile dispersion. Training
 * comes from {@link SoldierTrainingStore}; exhaustion is owned by BattleMechanicsManager and
 * passed in. Legacy XP no longer feeds any capability directly.</p>
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class TroopStatService {
    private static final UUID ENCUMBRANCE_SPEED_ID = RTSModifierIds.ENCUMBRANCE_SPEED;
    /** Native Recruit foot movement attribute (RecruitEntity.setAttributes). Mobility 100. */
    public static final double FOOT_REFERENCE_SPEED = 0.30D;
    /** Provisional: horse movement attribute to foot-equivalent speed (0.225 horse ~ 140 Mobility). */
    public static final double MOUNT_SPEED_EQUIVALENCE = 1.87D;
    private static final String WEIGHT_KEY = "RecruitsRTSCarriedWeight";
    private static final String CAPACITY_KEY = "RecruitsRTSCarryCapacity";
    private static final String LOAD_RATIO_KEY = "RecruitsRTSLoadRatio";
    private static final Map<UUID, LiveState> LIVE = new ConcurrentHashMap<>();
    /**
     * Pooled load ratio per formation (sum of carried weight / sum of capacity). Movement uses
     * the pooled value so soldiers in identical kit march at one pace: per-soldier inventories
     * diverge through looted armour, picked-up blocks and uneven ammunition, which used to make
     * individual members of the same unit dramatically slower than their neighbours.
     */
    private static final Map<UUID, Double> GROUP_LOAD_RATIO = new ConcurrentHashMap<>();

    /** Called by the battle sampler once per interval with the group's summed load. */
    public static void updateGroupLoad(UUID groupId, double totalWeight, double totalCapacity, int members) {
        if (groupId == null) return;
        if (members < 2 || totalCapacity <= 0.0D) {
            GROUP_LOAD_RATIO.remove(groupId);
            return;
        }
        GROUP_LOAD_RATIO.put(groupId, totalWeight / totalCapacity);
    }

    public static void retainGroupLoads(java.util.Set<UUID> liveGroups) {
        GROUP_LOAD_RATIO.keySet().retainAll(liveGroups);
    }

    /** The load ratio that drives movement: the formation's pooled ratio when available. */
    static double movementLoadRatio(AbstractRecruitEntity recruit, double individualRatio) {
        UUID group = recruit.getGroup();
        Double pooled = group == null ? null : GROUP_LOAD_RATIO.get(group);
        return pooled == null ? individualRatio : pooled;
    }

    private TroopStatService() { }

    /** Current RTS inventory multiplier for formation-anchor pacing (1 = unencumbered). */
    public static double encumbranceSpeedScale(LivingEntity carrier) {
        if (carrier == null) return 1.0D;
        AttributeInstance speed = carrier.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) return 1.0D;
        AttributeModifier modifier = speed.getModifier(ENCUMBRANCE_SPEED_ID);
        if (modifier == null || modifier.getOperation() != AttributeModifier.Operation.MULTIPLY_TOTAL) return 1.0D;
        return Math.max(0.01D, Math.min(1.0D, 1.0D + modifier.getAmount()));
    }

    public static SoldierStats sample(AbstractRecruitEntity recruit, double fatigue) {
        if (recruit == null || !recruit.isAlive()) return SoldierStats.EMPTY;
        Load load = calculateLoad(recruit);
        double ratio = load.capacity <= 0.0D ? 0.0D : load.weight / load.capacity;
        double movementRatio = movementLoadRatio(recruit, ratio);
        double movementPenalty = RTSServerConfig.ENCUMBRANCE_ENABLED.get()
                ? Math.min(RTSServerConfig.ENCUMBRANCE_MAX_SPEED_PENALTY.get(), Encumbrance.movementPenalty(movementRatio)) : 0.0D;
        LivingEntity carrier = recruit.getVehicle() instanceof LivingEntity living ? living : recruit;
        if (carrier != recruit) movementPenalty /= 1.75D;
        applyCarrier(recruit, carrier, -movementPenalty);

        recruit.getPersistentData().putDouble(WEIGHT_KEY, load.weight);
        recruit.getPersistentData().putDouble(CAPACITY_KEY, load.capacity);
        recruit.getPersistentData().putDouble(LOAD_RATIO_KEY, ratio);

        double excess = Math.max(0.0D, ratio - 0.55D);
        double fatigueGain = RTSServerConfig.ENCUMBRANCE_ENABLED.get()
                ? Math.min(3.0D, 1.0D + excess * RTSServerConfig.ENCUMBRANCE_FATIGUE_SCALE.get()) : 1.0D;
        double fatigueRecovery = 1.0D / (1.0D + excess * 1.60D);
        if (!RTSServerConfig.ENCUMBRANCE_ENABLED.get()) fatigueRecovery = 1.0D;
        double[] training = SoldierTrainingStore.read(recruit);
        Map<Capability, CapabilityValue> capabilities = capabilities(recruit, carrier, fatigue, training);
        SoldierStats result = new SoldierStats(capabilities, training, role(recruit), load.weight, load.capacity, ratio,
                fatigueGain, fatigueRecovery, load.ammunition, load.food, fatigue, load.foodWeight, load.loaded);
        LiveState state = LIVE.computeIfAbsent(recruit.getUUID(), ignored -> new LiveState());
        state.stats = result;
        state.sampleTick = recruit.level().getGameTime();
        return result;
    }

    public static SoldierStats current(AbstractRecruitEntity recruit) {
        if (recruit == null) return SoldierStats.EMPTY;
        LiveState state = LIVE.get(recruit.getUUID());
        if (state != null && state.sampleTick >= recruit.level().getGameTime() - 10L) return state.stats;
        // Off the server thread, never touch the entity's NBT or inventory: use the last sample.
        if (!ee.lastpagans.recruitsrtscamera.runtime.ServerThreadGate.onServerThread(recruit.level())) {
            return state == null ? SoldierStats.EMPTY : state.stats;
        }
        double fatigue = recruit.getPersistentData().getDouble("RecruitsRTSCameraFatigue");
        return sample(recruit, fatigue);
    }

    /** Rebuild exhaustion-dependent capabilities without rescanning the inventory. */
    public static SoldierStats updateFatigue(AbstractRecruitEntity recruit, double fatigue) {
        SoldierStats old = current(recruit);
        LivingEntity carrier = recruit.getVehicle() instanceof LivingEntity living ? living : recruit;
        double[] training = old.training() == null ? SoldierTrainingStore.read(recruit) : old.training();
        SoldierStats updated = new SoldierStats(capabilities(recruit, carrier, fatigue, training), training,
                role(recruit), old.carriedWeight(), old.capacity(), old.loadRatio(),
                old.fatigueGainMultiplier(), old.fatigueRecoveryMultiplier(), old.ammunition(), old.food(), fatigue,
                old.foodWeight(), old.loaded());
        LiveState state = LIVE.computeIfAbsent(recruit.getUUID(), ignored -> new LiveState());
        state.stats = updated;
        state.sampleTick = recruit.level().getGameTime();
        return updated;
    }

    /** Training changed (drill or an administrator edit): refresh the cached sample once. */
    public static void trainingChanged(AbstractRecruitEntity recruit, double[] training) {
        LiveState state = LIVE.get(recruit.getUUID());
        if (state == null || state.stats == SoldierStats.EMPTY) return;
        SoldierStats old = state.stats;
        LivingEntity carrier = recruit.getVehicle() instanceof LivingEntity living ? living : recruit;
        state.stats = new SoldierStats(capabilities(recruit, carrier, old.exhaustion(), training), training,
                old.role(), old.carriedWeight(), old.capacity(), old.loadRatio(), old.fatigueGainMultiplier(),
                old.fatigueRecoveryMultiplier(), old.ammunition(), old.food(), old.exhaustion(),
                old.foodWeight(), old.loaded());
    }

    /**
     * The last authoritative sample, or null when none exists or it is older than
     * {@code maxAgeTicks}. Never samples, never touches the entity's inventory or NBT: the
     * read-only inspection overlay uses this.
     */
    public static SoldierStats cached(AbstractRecruitEntity recruit, long maxAgeTicks) {
        if (recruit == null) return null;
        LiveState state = LIVE.get(recruit.getUUID());
        if (state == null || state.stats == SoldierStats.EMPTY) return null;
        return state.sampleTick >= recruit.level().getGameTime() - Math.max(0L, maxAgeTicks) ? state.stats : null;
    }

    public static double capability(AbstractRecruitEntity recruit, Capability capability) {
        CapabilityValue value = current(recruit).capabilities().get(capability);
        return value == null ? 0.0D : value.value();
    }

    /** The soldier's actual service role from mount and usable equipment. */
    public static TrainingMath.Role role(AbstractRecruitEntity recruit) {
        if (recruit.getVehicle() instanceof LivingEntity) return TrainingMath.Role.MOUNTED;
        if (RangedWeaponEligibility.hasRangedWeapon(recruit)) return TrainingMath.Role.MISSILE;
        return TrainingMath.Role.FOOT;
    }

    private static Map<Capability, CapabilityValue> capabilities(
            AbstractRecruitEntity recruit, LivingEntity carrier, double fatigue, double[] training
    ) {
        ItemStack weapon = TroopEquipmentCompat.equippedCombatWeapon(recruit);
        boolean mounted = carrier != recruit;
        boolean ranged = RangedWeaponEligibility.hasRangedWeapon(recruit);
        boolean heavyRanged = ranged && (weapon.getItem() instanceof CrossbowItem
                || TroopEquipmentCompat.isMusketGun(recruit.getMainHandItem())
                || TroopEquipmentCompat.isMusketGun(recruit.getOffhandItem()));
        boolean shield = recruit.getOffhandItem().getItem() instanceof ShieldItem;
        double toughness = recruit.getAttribute(Attributes.ARMOR_TOUGHNESS) == null ? 0.0D
                : recruit.getAttributeValue(Attributes.ARMOR_TOUGHNESS);

        double carrierBase;
        double encumbranceLoss = 0.0D;
        AttributeInstance carrierSpeed = carrier.getAttribute(Attributes.MOVEMENT_SPEED);
        double rawBase = carrierSpeed == null ? FOOT_REFERENCE_SPEED : carrierSpeed.getBaseValue();
        carrierBase = mounted ? rawBase * MOUNT_SPEED_EQUIVALENCE : rawBase;
        if (carrierSpeed != null) {
            AttributeModifier encumbrance = carrierSpeed.getModifier(ENCUMBRANCE_SPEED_ID);
            if (encumbrance != null) encumbranceLoss = carrierBase * Math.max(0.0D, -encumbrance.getAmount());
        }
        double exhaustionLoss = 0.0D;
        if (!mounted) {
            AttributeInstance own = recruit.getAttribute(Attributes.MOVEMENT_SPEED);
            AttributeModifier tired = own == null ? null : own.getModifier(RTSModifierIds.EXHAUSTION_SPEED);
            if (tired != null) exhaustionLoss = (carrierBase - encumbranceLoss) * Math.max(0.0D, -tired.getAmount());
        }
        boolean charge = chargeWeapon(weapon);
        // Temporary command term: only from this regiment's present, eligible assigned officer.
        java.util.Map<Capability, Double> command = ee.lastpagans.recruitsrtscamera.battle.OfficerService
                .commandContribution(recruit, new ee.lastpagans.recruitsrtscamera.regiment.CommandMath.Role(mounted, ranged, charge));
        return CapabilityMath.evaluate(new CapabilityMath.SoldierInputs(
                mounted, ranged, heavyRanged, recruit.getArmorValue(), toughness, shield,
                charge, fatigue, training, carrierBase, encumbranceLoss, exhaustionLoss,
                FOOT_REFERENCE_SPEED), command);
    }

    private static boolean chargeWeapon(ItemStack weapon) {
        if (weapon == null || weapon.isEmpty()) return false;
        if (weapon.getItem() instanceof TridentItem) return true;
        String path = BuiltInRegistries.ITEM.getKey(weapon.getItem()).getPath();
        return path.contains("lance") || path.contains("spear") || path.contains("pike") || path.contains("halberd");
    }

    /**
     * One pass over the inventory: total weight (stackWeight), carried food items and the weight
     * those food stacks contribute (the same stackWeight values, so food mass is never computed
     * twice under another formula), and ammunition compatible with the ranged weapons the
     * recruit actually carries. Arrows in a musketeer's pack are not cartridges.
     */
    private static Load calculateLoad(AbstractRecruitEntity recruit) {
        Container inventory = recruit.getInventory();
        if (inventory == null) return new Load(0.0D, capacity(recruit), 0, 0, 0.0D, false);
        double total = 0.0D;
        double foodWeight = 0.0D;
        int food = 0;
        int broadAmmunition = 0, bowAmmunition = 0, crossbowAmmunition = 0, cartridges = 0, musketBalls = 0, throwables = 0, tridents = 0;
        boolean bow = false, crossbow = false, musket = false, boomstick = false, throwing = false, trident = false;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack == null || stack.isEmpty()) continue;
            double weight = stackWeight(recruit, stack);
            total += weight;
            int count = stack.getCount();
            if (stack.getItem().getFoodProperties() != null) {
                food += count;
                foodWeight += weight;
            }
            if (isAmmunition(stack)) broadAmmunition += count;
            if (BOW_AMMUNITION.test(stack)) bowAmmunition += count;
            if (CROSSBOW_AMMUNITION.test(stack) || isNamedBolt(stack)) crossbowAmmunition += count;
            if (TroopEquipmentCompat.isMusketCartridge(stack)) cartridges += count;
            if (TroopEquipmentCompat.isBoomstickAmmunition(stack)) musketBalls += count;
            if (ThrowableWeaponManager.isSupportedThrowable(stack)) { throwables += count; throwing = true; }
            Item item = stack.getItem();
            if (TroopEquipmentCompat.isMusketGun(stack)) musket = true;
            else if (TroopEquipmentCompat.isBoomstickGun(stack)) boomstick = true;
            else if (item instanceof CrossbowItem) crossbow = true;
            else if (item instanceof ProjectileWeaponItem) bow = true;
            if (item instanceof TridentItem) { tridents += count; trident = true; }
        }
        for (ItemStack held : new ItemStack[]{recruit.getMainHandItem(), recruit.getOffhandItem()}) {
            if (held == null || held.isEmpty()) continue;
            if (TroopEquipmentCompat.isMusketGun(held)) musket = true;
            else if (TroopEquipmentCompat.isBoomstickGun(held)) boomstick = true;
            else if (held.getItem() instanceof CrossbowItem) crossbow = true;
            else if (held.getItem() instanceof ProjectileWeaponItem) bow = true;
        }
        int compatible = 0;
        if (musket) compatible += cartridges;
        if (boomstick) compatible += musketBalls;
        if (crossbow) compatible += crossbowAmmunition;
        else if (bow) compatible += bowAmmunition;
        if (throwing) compatible += throwables;
        if (trident) compatible += tridents;
        if (!musket && !boomstick && !crossbow && !bow && !throwing && !trident) {
            // Ranged recruit classes whose weapon is supplied by an optional mod we cannot
            // identify keep the earlier recognised-ammunition count rather than reading zero.
            compatible = broadAmmunition;
        }
        boolean loaded = CrossbowItem.isCharged(recruit.getMainHandItem()) || CrossbowItem.isCharged(recruit.getOffhandItem());
        return new Load(total, capacity(recruit), compatible, food, foodWeight, loaded);
    }

    private static final java.util.function.Predicate<ItemStack> BOW_AMMUNITION = ProjectileWeaponItem.ARROW_ONLY;
    private static final java.util.function.Predicate<ItemStack> CROSSBOW_AMMUNITION = ProjectileWeaponItem.ARROW_OR_FIREWORK;

    private static boolean isNamedBolt(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().contains("bolt");
    }

    private static double capacity(AbstractRecruitEntity recruit) {
        double capacity = recruit instanceof BowmanEntity || recruit instanceof CrossBowmanEntity
                || recruit instanceof NomadEntity ? RTSServerConfig.ENCUMBRANCE_RANGED_CAPACITY.get()
                : RTSServerConfig.ENCUMBRANCE_FOOT_CAPACITY.get();
        if (recruit.getVehicle() instanceof LivingEntity) capacity += RTSServerConfig.ENCUMBRANCE_MOUNTED_BONUS.get();
        return capacity;
    }

    private static double stackWeight(AbstractRecruitEntity recruit, ItemStack stack) {
        int count = stack.getCount();
        if (stack.is(RTSTags.ENCUMBRANCE_WEIGHTLESS)) return 0.0D;
        if (stack.is(RTSTags.ENCUMBRANCE_LIGHT)) return count * 0.05D;
        if (stack.is(RTSTags.ENCUMBRANCE_HEAVY)) return count * 1.0D;
        if (stack.is(RTSTags.ENCUMBRANCE_VERY_HEAVY)) return count * 2.5D;
        // Bowman equipment training includes bundled javelins. Ordinary infantry can
        // carry a few, but using every inventory slot as a pila cart rapidly overloads
        // them; a Bowman can sustain a real missile-unit ammunition reserve.
        if (ThrowableWeaponManager.isSupportedThrowable(stack)) {
            return count * (recruit instanceof BowmanEntity ? 0.22D : 2.75D);
        }
        double integratedWeight = TroopEquipmentCompat.explicitEquipmentWeight(stack);
        if (Double.isFinite(integratedWeight)) return count * integratedWeight;
        Item item = stack.getItem();
        if (stack.is(ItemTags.ARROWS) || isNamedAmmunition(stack)) return count * 0.04D;
        if (item instanceof ArmorItem armor) return count * (1.5D + armor.getDefense() * 1.15D);
        if (item instanceof ShieldItem) return count * 6.0D;
        if (item instanceof CrossbowItem) return count * 5.0D;
        if (item instanceof BowItem) return count * 2.5D;
        if (item instanceof TridentItem) return count * 7.0D;
        if (item instanceof AxeItem) return count * 6.0D;
        if (item instanceof SwordItem) return count * 4.0D;
        if (item instanceof DiggerItem) return count * 5.0D;
        if (item instanceof ProjectileWeaponItem) return count * 4.0D;
        if (item instanceof PotionItem) return count * 0.8D;
        if (item.getFoodProperties() != null) {
            double nutrition = item.getFoodProperties().getNutrition();
            double saturation = nutrition * item.getFoodProperties().getSaturationModifier() * 2.0D;
            // Weight nutritious, sustaining rations more heavily without performing any
            // recipe lookup. Eight remain practical; the 38-piece hard carry limit is a
            // substantial campaign load for bread and even heavier for cooked meat.
            return count * (0.30D + nutrition * 0.055D + saturation * 0.045D);
        }
        if (item instanceof BlockItem) return count * 0.18D;
        return count * (stack.getMaxStackSize() <= 1 ? 1.25D : 0.05D);
    }

    private static boolean isAmmunition(ItemStack stack) {
        return stack.is(ItemTags.ARROWS) || isNamedAmmunition(stack)
                || ThrowableWeaponManager.isSupportedThrowable(stack) || TroopEquipmentCompat.isMusketCartridge(stack)
                || TroopEquipmentCompat.isBoomstickAmmunition(stack);
    }

    private static boolean isNamedAmmunition(ItemStack stack) {
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        return path.contains("bolt") || path.contains("cartridge") || path.contains("bullet")
                || path.contains("cannon_ball");
    }

    private static void applyCarrier(AbstractRecruitEntity recruit, LivingEntity carrier, double amount) {
        LiveState state = LIVE.computeIfAbsent(recruit.getUUID(), ignored -> new LiveState());
        if (state.carrier != null && state.carrier != carrier) removeModifier(state.carrier);
        state.carrier = carrier;
        AttributeInstance speed = carrier.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) return;
        AttributeModifier existing = speed.getModifier(ENCUMBRANCE_SPEED_ID);
        if (existing != null && Math.abs(existing.getAmount() - amount) <= 1.0E-4D) return;
        if (existing != null) speed.removeModifier(ENCUMBRANCE_SPEED_ID);
        if (amount < -1.0E-5D) speed.addTransientModifier(new AttributeModifier(
                ENCUMBRANCE_SPEED_ID, "RTS inventory encumbrance", amount,
                AttributeModifier.Operation.MULTIPLY_TOTAL));
    }

    private static void removeModifier(LivingEntity entity) {
        if (entity == null) return;
        AttributeInstance speed = entity.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) speed.removeModifier(ENCUMBRANCE_SPEED_ID);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMeleeAttack(LivingAttackEvent event) {
        if (event.getEntity().level().isClientSide
                || !(event.getSource().getEntity() instanceof AbstractRecruitEntity attacker)
                || event.getSource().getDirectEntity() != attacker) return;
        double skill = capability(attacker, Capability.MELEE_SKILL);
        double defence = event.getEntity() instanceof AbstractRecruitEntity defender
                ? capability(defender, Capability.MELEE_DEFENCE) : CapabilityMath.UNRATED_DEFENCE;
        if (attacker.getRandom().nextDouble() > CapabilityMath.meleeHitChance(skill, defence)) event.setCanceled(true);
    }

    /**
     * Missile Skill only widens or narrows dispersion around the direction the weapon (and the
     * RTS ballistic arc) already chose. It never homes, never adds ammunition and never changes
     * cadence.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onProjectile(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || event.isCanceled()
                || !(event.getEntity() instanceof net.minecraft.world.entity.projectile.Projectile projectile)
                || !(projectile.getOwner() instanceof AbstractRecruitEntity shooter)) return;
        Vec3 velocity = projectile.getDeltaMovement();
        double speed = velocity.length();
        if (speed < 1.0E-4D) return;
        CapabilityValue skill = current(shooter).capabilities().get(Capability.MISSILE_SKILL);
        if (skill == null || !skill.available()) return;
        double sigma = CapabilityMath.missileDispersion(skill.value());
        Vec3 forward = velocity.scale(1.0D / speed);
        Vec3 side = Math.abs(forward.y) > 0.98D ? new Vec3(1.0D, 0.0D, 0.0D) : forward.cross(new Vec3(0.0D, 1.0D, 0.0D)).normalize();
        Vec3 up = side.cross(forward).normalize();
        Vec3 deflected = forward
                .add(side.scale(shooter.getRandom().nextGaussian() * sigma))
                .add(up.scale(shooter.getRandom().nextGaussian() * sigma * 0.6D))
                .normalize().scale(speed);
        projectile.setDeltaMovement(deflected);
    }

    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide && event.getEntity() instanceof AbstractRecruitEntity recruit) {
            LiveState state = LIVE.remove(recruit.getUUID());
            if (state != null) removeModifier(state.carrier);
        }
    }

    @SubscribeEvent
    public static void onStop(ServerStoppedEvent event) {
        GROUP_LOAD_RATIO.clear();
        LIVE.values().forEach(state -> removeModifier(state.carrier));
        LIVE.clear();
    }

    public record SoldierStats(
            Map<Capability, CapabilityValue> capabilities,
            double[] training,
            TrainingMath.Role role,
            double carriedWeight,
            double capacity,
            double loadRatio,
            double fatigueGainMultiplier,
            double fatigueRecoveryMultiplier,
            int ammunition,
            int food,
            double exhaustion,
            double foodWeight,
            boolean loaded
    ) {
        public static final SoldierStats EMPTY = new SoldierStats(
                Map.of(), null, TrainingMath.Role.FOOT, 0.0D, 1.0D, 0.0D, 1.0D, 1.0D, 0, 0, 0.0D, 0.0D, false);

        /** True when the recruit carries a usable ranged weapon (Missile Skill is available). */
        public boolean canShoot() {
            CapabilityValue value = capabilities.get(Capability.MISSILE_SKILL);
            return value != null && value.available();
        }

        public double value(Capability capability) {
            CapabilityValue value = capabilities.get(capability);
            return value == null ? 0.0D : value.value();
        }
    }

    private record Load(double weight, double capacity, int ammunition, int food, double foodWeight, boolean loaded) { }

    private static final class LiveState {
        LivingEntity carrier;
        SoldierStats stats = SoldierStats.EMPTY;
        long sampleTick = Long.MIN_VALUE;
    }
}
