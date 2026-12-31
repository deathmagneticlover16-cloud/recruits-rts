package ee.lastpagans.recruitsrtscamera.network;

import ee.lastpagans.recruitsrtscamera.combat.RTSGroupAttackManager;
import ee.lastpagans.recruitsrtscamera.server.ServerPacketGuard;
import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.util.FormationUtils;
import com.talhanation.recruits.util.RecruitCommanderUtil;
import ee.lastpagans.recruitsrtscamera.compat.SiegeWeaponsCompat;
import ee.lastpagans.recruitsrtscamera.compat.SmallShipsCompat;
import ee.lastpagans.recruitsrtscamera.compat.TrottingWagonsDrivingManager;
import ee.lastpagans.recruitsrtscamera.formation.FormationPreservationMath;
import ee.lastpagans.recruitsrtscamera.formation.FormationService;
import ee.lastpagans.recruitsrtscamera.movement.RTSMovementBoostManager;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Double-RMB hasty movement. Unlike 0.4.1, this is still a formation-preserving
 * translation order: group spacing, native formation runtime shape, frontage depth, and
 * custom freehand slots are retained. The difference is only travel pace/cohesion.
 */
public record HastyMoveGroupsPacket(List<UUID> groupIds, Vec3 target) {
    private static final double MAX_TARGET_DISTANCE = 336.0D;

    public HastyMoveGroupsPacket {
        int size = Math.min(groupIds.size(), ServerGroupResolver.MAX_GROUPS_PER_ORDER);
        groupIds = List.copyOf(groupIds.subList(0, size));
        target = target == null ? Vec3.ZERO : target;
    }

    public HastyMoveGroupsPacket(List<UUID> groupIds, BlockPos target) {
        this(groupIds, Vec3.atBottomCenterOf(target));
    }

    public static void encode(HastyMoveGroupsPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.groupIds.size());
        for (UUID groupId : packet.groupIds) {
            buffer.writeUUID(groupId);
        }
        buffer.writeDouble(packet.target.x);
        buffer.writeDouble(packet.target.y);
        buffer.writeDouble(packet.target.z);
    }

    public static HastyMoveGroupsPacket decode(FriendlyByteBuf buffer) {
        int declaredSize = Math.max(0, Math.min(128, buffer.readVarInt()));
        List<UUID> groups = new ArrayList<>(Math.min(declaredSize, ServerGroupResolver.MAX_GROUPS_PER_ORDER));
        for (int i = 0; i < declaredSize; i++) {
            UUID id = buffer.readUUID();
            if (groups.size() < ServerGroupResolver.MAX_GROUPS_PER_ORDER) {
                groups.add(id);
            }
        }
        return new HastyMoveGroupsPacket(groups, new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()));
    }

    public static void handle(HastyMoveGroupsPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        // Battlefield instructions travel to the regiment: OrderIntake plans them now and
        // OrderTransmission delivers each regiment's part on its own due tick.
        context.enqueueWork(() -> OrderIntake.submit(context.getSender(), packet));
        context.setPacketHandled(true);
    }

    static void execute(HastyMoveGroupsPacket packet, ServerPlayer sender) {
        if (packet.groupIds.isEmpty()) {
            return;
        }
        if (RTSGroupAttackManager.rejectMoveDuringCombatGrace(sender, packet.groupIds)) return;
        if (!Double.isFinite(packet.target.x) || !Double.isFinite(packet.target.y) || !Double.isFinite(packet.target.z)) {
            return;
        }
        BlockPos targetBlock = BlockPos.containing(packet.target);
        if (!sender.serverLevel().hasChunkAt(targetBlock)) {
            sender.displayClientMessage(Component.literal("That destination is not loaded."), true);
            return;
        }
        if (sender.distanceToSqr(
                packet.target.x, packet.target.y, packet.target.z
        ) > MAX_TARGET_DISTANCE * MAX_TARGET_DISTANCE) {
            sender.displayClientMessage(Component.literal("That destination is outside tactical range."), true);
            return;
        }

        Map<UUID, List<AbstractRecruitEntity>> groups = ServerGroupResolver.resolve(sender, packet.groupIds);
        if (groups.isEmpty()) {
            sender.displayClientMessage(Component.literal("No loaded owned recruits were found."), true);
            return;
        }
        if (!ee.lastpagans.recruitsrtscamera.battle.RegimentOrderRegistry.request(sender, groups.keySet(), ee.lastpagans.recruitsrtscamera.regiment.RegimentOrders.Order.MOVE)) return;
        // Only an accepted order replaces the current movement: cancel the old route/attack here,
        // after every validation, never before (a refused order leaves the movement untouched).
        RouteManager.cancel(sender, packet.groupIds);
        RTSGroupAttackManager.cancelOwned(sender, packet.groupIds);

        BlockPos armySurface = FormationUtils.getPositionOrSurface(sender.serverLevel(), targetBlock);
        Vec3 armyTarget = new Vec3(packet.target.x, armySurface.getY(), packet.target.z);

        List<UUID> ids = new ArrayList<>(groups.keySet());
        List<FormationPreservationMath.Point> currentCenters = new ArrayList<>(ids.size());
        for (UUID groupId : ids) {
            Vec3 center = groupCenter(groups.get(groupId));
            currentCenters.add(new FormationPreservationMath.Point(center.x, center.z));
        }
        List<FormationPreservationMath.Point> translated = FormationPreservationMath.translateGroupCenters(
                currentCenters,
                new FormationPreservationMath.Point(armyTarget.x, armyTarget.z)
        );

        int ordered = 0;
        int cavalry = 0;
        int preserved = 0;
        int artilleryGuns = 0;
        int ships = 0;
        int chariots = 0;
        for (int i = 0; i < ids.size(); i++) {
            UUID groupId = ids.get(i);
            List<AbstractRecruitEntity> recruits = groups.get(groupId);
            FormationPreservationMath.Point translatedCenter = translated.get(i);
            BlockPos surface = FormationUtils.getPositionOrSurface(
                    sender.serverLevel(),
                    BlockPos.containing(translatedCenter.x(), armySurface.getY(), translatedCenter.z())
            );
            Vec3 groupTarget = new Vec3(translatedCenter.x(), surface.getY(), translatedCenter.z());

            RecruitCommanderUtil.setRecruitsClearTargets(recruits);
            float facingYaw = FormationService.currentFacing(
                    sender.serverLevel(), groupId, recruits, sender.getYRot()
            );
            SiegeWeaponsCompat.BatteryOrder battery = SiegeWeaponsCompat.commandBatteryLine(
                    sender, recruits, groupTarget, facingYaw, null
            );
            SmallShipsCompat.FleetOrder fleet = SmallShipsCompat.commandFleetFormation(
                    sender, recruits, groupTarget, facingYaw,
                    FormationService.activeKind(sender.serverLevel(), groupId), null
            );
            int movedChariots = TrottingWagonsDrivingManager.commandFormation(
                    sender, groupId, recruits, groupTarget, facingYaw,
                    FormationService.activeKind(sender.serverLevel(), groupId), true);
            List<AbstractRecruitEntity> formationRecruits = SiegeWeaponsCompat.withoutAttachedArtillery(recruits);
            formationRecruits = SmallShipsCompat.withoutAttachedShips(formationRecruits);
            formationRecruits = TrottingWagonsDrivingManager.withoutCrews(formationRecruits);

            boolean groupPreserved = false;
            if (!formationRecruits.isEmpty()) {
                if (FormationService.movePreserved(sender, groupId, formationRecruits, groupTarget)) {
                    groupPreserved = true;
                } else {
                    RecruitCommanderUtil.setRecruitsMove(formationRecruits, surface);
                }
                cavalry += RTSMovementBoostManager.registerHastyMove(sender, groupId, formationRecruits);
            }
            if (battery.movedAny()) {
                artilleryGuns += battery.guns();
                FormationService.rememberFacing(sender.serverLevel(), groupId, facingYaw);
                groupPreserved = true;
            }
            if (fleet.movedAny()) {
                ships += fleet.ships();
                FormationService.rememberFacing(sender.serverLevel(), groupId, facingYaw);
                groupPreserved = true;
            }
            if (movedChariots > 0) {
                chariots += movedChariots;
                FormationService.rememberFacing(sender.serverLevel(), groupId, facingYaw);
                groupPreserved = true;
            }
            if (groupPreserved) {
                preserved++;
            }
            ordered += recruits.size();
        }

        sender.displayClientMessage(Component.literal(
                "Hasty move: " + groups.size() + " group(s), " + ordered + " recruits"
                        + (preserved == groups.size() ? " · formation preserved" : "")
                        + (cavalry > 0 ? " · cavalry pace enabled" : "")
                        + (artilleryGuns > 0 ? " · artillery uses native battery movement" : "")
                        + (ships > 0 ? " · ships use native Captain sailing (no hasty boost)" : "")
                        + (chariots > 0 ? " · " + chariots + " chariot(s) running" : "")
        ), true);
    }

    private static Vec3 groupCenter(List<AbstractRecruitEntity> recruits) {
        double x = 0.0D;
        double y = 0.0D;
        double z = 0.0D;
        for (AbstractRecruitEntity recruit : recruits) {
            x += recruit.getX();
            y += recruit.getY();
            z += recruit.getZ();
        }
        double inv = 1.0D / Math.max(1, recruits.size());
        return new Vec3(x * inv, y * inv, z * inv);
    }
}
