package ee.lastpagans.recruitsrtscamera.network;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import ee.lastpagans.recruitsrtscamera.command.GroupIntent;
import ee.lastpagans.recruitsrtscamera.command.OrderChannel;
import ee.lastpagans.recruitsrtscamera.command.OrderTransmission;
import ee.lastpagans.recruitsrtscamera.formation.CustomFormationMath;
import ee.lastpagans.recruitsrtscamera.formation.FormationPreservationMath;
import ee.lastpagans.recruitsrtscamera.formation.FrontageMath;
import ee.lastpagans.recruitsrtscamera.formation.SpecializedFormations;
import ee.lastpagans.recruitsrtscamera.regiment.RegimentOrders.Order;
import ee.lastpagans.recruitsrtscamera.server.ServerPacketGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Ingress of every player battlefield instruction. Runs on the server thread when the packet
 * arrives: applies the rate/permission guard once, resolves the selection, fixes each
 * regiment's part of a collective plan (translated centres, frontage segments, route offsets,
 * custom stroke spans, rotation pivot, preset slots) from the army as it stands now, and hands
 * the immutable per-regiment intents to {@link OrderTransmission}. Each intent later executes
 * through the packet's existing single-regiment handler.
 */
public final class OrderIntake {
    private OrderIntake() { }

    /** Generic intent that replays a validated single-regiment copy of an order packet. */
    record PacketIntent(UUID groupId, OrderChannel channel, String label, Order order, Record packet,
                        GroupIntent.Preview preview) implements GroupIntent {
        @Override
        public void execute(ServerPlayer sender) { dispatch(packet, sender); }

        /** Identity ignores the preview: re-clicking the same order coalesces even if the target moved. */
        @Override
        public boolean equals(Object other) {
            return other instanceof PacketIntent o && groupId.equals(o.groupId) && channel == o.channel
                    && java.util.Objects.equals(label, o.label) && order == o.order && packet.equals(o.packet);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(groupId, channel, label, order, packet);
        }
    }

    record RotateIntent(UUID groupId, float deltaDegrees, Vec3 pivot) implements GroupIntent {
        public OrderChannel channel() { return OrderChannel.FACING; }
        public String label() { return "Wheel " + Math.round(deltaDegrees) + "°"; }
        public Order order() { return null; }
        public void execute(ServerPlayer sender) {
            RotateFormationPacket.execute(new RotateFormationPacket(List.of(groupId), deltaDegrees), sender, pivot);
        }
    }

    record PresetIntent(UUID groupId, String presetName, ArmyPresetPacket.Planned planned) implements GroupIntent {
        public OrderChannel channel() { return OrderChannel.MOVEMENT; }
        public String label() { return "Deploy: " + presetName; }
        public Order order() { return Order.MOVE; }
        public void execute(ServerPlayer sender) { ArmyPresetPacket.deliver(sender, groupId, planned); }
        public Preview preview() { return Preview.point(new Vec3(planned.x(), planned.y(), planned.z())); }
    }

    /** Same-tick translate deltas, so a combined drag (move + wheel) pivots about the new centre. */
    private static final Map<UUID, Map<UUID, Vec3>> TRANSLATED = new HashMap<>();
    private static final Map<UUID, Long> TRANSLATED_TICK = new HashMap<>();

    private static void dispatch(Record packet, ServerPlayer sender) {
        if (packet instanceof MoveGroupsPacket p) MoveGroupsPacket.execute(p, sender);
        else if (packet instanceof HastyMoveGroupsPacket p) HastyMoveGroupsPacket.execute(p, sender);
        else if (packet instanceof SlowMoveGroupsPacket p) SlowMoveGroupsPacket.execute(p, sender);
        else if (packet instanceof AttackGroupsPacket p) AttackGroupsPacket.execute(p, sender);
        else if (packet instanceof HaltGroupsPacket p) HaltGroupsPacket.execute(p, sender);
        else if (packet instanceof FrontageGroupsPacket p) FrontageGroupsPacket.execute(p, sender);
        else if (packet instanceof TranslateGroupsPacket p) TranslateGroupsPacket.execute(p, sender);
        else if (packet instanceof RouteGroupsPacket p) RouteGroupsPacket.execute(p, sender);
        else if (packet instanceof SetFormationPacket p) SetFormationPacket.execute(p, sender);
        else if (packet instanceof CustomFormationPacket p) CustomFormationPacket.execute(p, sender);
        else if (packet instanceof FormationSpacingPacket p) FormationSpacingPacket.execute(p, sender);
        else if (packet instanceof FireControlPacket p) FireControlPacket.execute(p, sender);
        else if (packet instanceof MovementPacePacket p) MovementPacePacket.execute(p, sender);
        else if (packet instanceof TacticsControlPacket p) TacticsControlPacket.execute(p, sender);
        else if (packet instanceof StrategicFirePacket p) StrategicFirePacket.execute(p, sender);
        else if (packet instanceof AggroStancePacket p) AggroStancePacket.execute(p, sender);
    }

    /** Forget a commander's same-tick translation pivots (logout / server stop). */
    public static void forget(UUID player) {
        TRANSLATED.remove(player);
        TRANSLATED_TICK.remove(player);
    }

    public static void submit(ServerPlayer sender, Record packet) {
        if (sender == null || packet == null) return;
        ServerPacketGuard.Lane lane = packet instanceof CustomFormationPacket ? ServerPacketGuard.Lane.CUSTOM : ServerPacketGuard.Lane.NORMAL;
        if (!ServerPacketGuard.allow(sender, lane)) return;
        List<UUID> ids = groupIds(packet);
        if (ids.isEmpty()) return;
        Map<UUID, List<AbstractRecruitEntity>> groups = ServerGroupResolver.resolve(sender, ids);
        if (groups.isEmpty()) {
            sender.displayClientMessage(Component.literal("No loaded owned recruits were found."), true);
            return;
        }
        List<GroupIntent> intents = plan(sender, packet, groups);
        if (!intents.isEmpty()) OrderTransmission.submit(sender, intents);
    }

    private static List<UUID> groupIds(Record packet) {
        if (packet instanceof MoveGroupsPacket p) return p.groupIds();
        if (packet instanceof HastyMoveGroupsPacket p) return p.groupIds();
        if (packet instanceof SlowMoveGroupsPacket p) return p.groupIds();
        if (packet instanceof AttackGroupsPacket p) return p.groupIds();
        if (packet instanceof HaltGroupsPacket p) return p.groupIds();
        if (packet instanceof FrontageGroupsPacket p) return p.groupIds();
        if (packet instanceof TranslateGroupsPacket p) return p.groupIds();
        if (packet instanceof RouteGroupsPacket p) return p.groupIds();
        if (packet instanceof SetFormationPacket p) return p.groupIds();
        if (packet instanceof CustomFormationPacket p) return p.groupIds();
        if (packet instanceof RotateFormationPacket p) return p.groupIds();
        if (packet instanceof FormationSpacingPacket p) return p.groupIds();
        if (packet instanceof FireControlPacket p) return p.groupIds();
        if (packet instanceof MovementPacePacket p) return p.groupIds();
        if (packet instanceof TacticsControlPacket p) return p.groupIds();
        if (packet instanceof StrategicFirePacket p) return p.groupIds();
        if (packet instanceof ArmyPresetPacket p) return p.groupIds();
        if (packet instanceof AggroStancePacket p) return p.groupIds();
        return List.of();
    }

    private static List<GroupIntent> plan(ServerPlayer sender, Record packet, Map<UUID, List<AbstractRecruitEntity>> groups) {
        List<GroupIntent> out = new ArrayList<>();
        if (packet instanceof MoveGroupsPacket p) {
            for (Map.Entry<UUID, Vec3> e : translated(groups, p.target()).entrySet())
                out.add(intent(e.getKey(), OrderChannel.MOVEMENT, "Move", Order.MOVE,
                        new MoveGroupsPacket(List.of(e.getKey()), e.getValue()), GroupIntent.Preview.point(e.getValue())));
        } else if (packet instanceof HastyMoveGroupsPacket p) {
            for (Map.Entry<UUID, Vec3> e : translated(groups, p.target()).entrySet())
                out.add(intent(e.getKey(), OrderChannel.MOVEMENT, "Run", Order.MOVE,
                        new HastyMoveGroupsPacket(List.of(e.getKey()), e.getValue()), GroupIntent.Preview.point(e.getValue())));
        } else if (packet instanceof SlowMoveGroupsPacket p) {
            for (Map.Entry<UUID, Vec3> e : translated(groups, p.target()).entrySet())
                out.add(intent(e.getKey(), OrderChannel.MOVEMENT, "Advance slowly", Order.MOVE,
                        new SlowMoveGroupsPacket(List.of(e.getKey()), e.getValue()), GroupIntent.Preview.point(e.getValue())));
        } else if (packet instanceof AttackGroupsPacket p) {
            Entity target = sender.serverLevel().getEntity(p.targetEntityId());
            GroupIntent.Preview preview = target == null ? GroupIntent.Preview.NONE : GroupIntent.Preview.target(target.position());
            for (UUID id : groups.keySet())
                out.add(intent(id, OrderChannel.MOVEMENT, p.charge() ? "Charge" : "Engage", p.charge() ? Order.CHARGE : Order.ENGAGE,
                        new AttackGroupsPacket(List.of(id), p.targetEntityId(), p.charge()), preview));
        } else if (packet instanceof HaltGroupsPacket) {
            for (UUID id : groups.keySet())
                out.add(intent(id, OrderChannel.MOVEMENT, "Hold", Order.HOLD, new HaltGroupsPacket(List.of(id)), GroupIntent.Preview.NONE));
        } else if (packet instanceof FrontageGroupsPacket p) {
            planFrontage(p, groups, out);
        } else if (packet instanceof TranslateGroupsPacket p) {
            if (p.delta() == null || !finite(p.delta())) return out;
            long tick = sender.serverLevel().getGameTime();
            Map<UUID, Vec3> deltas = new HashMap<>();
            for (Map.Entry<UUID, List<AbstractRecruitEntity>> e : groups.entrySet()) {
                Vec3 to = center(e.getValue()).add(p.delta());
                deltas.put(e.getKey(), p.delta());
                out.add(intent(e.getKey(), OrderChannel.MOVEMENT, "Move", Order.MOVE,
                        new TranslateGroupsPacket(List.of(e.getKey()), p.delta()), GroupIntent.Preview.point(to)));
            }
            TRANSLATED.put(sender.getUUID(), deltas);
            TRANSLATED_TICK.put(sender.getUUID(), tick);
        } else if (packet instanceof RouteGroupsPacket p) {
            planRoute(p, groups, out);
        } else if (packet instanceof SetFormationPacket p) {
            for (Map.Entry<UUID, List<AbstractRecruitEntity>> e : groups.entrySet()) {
                String refusal = SpecializedFormations.refusal(p.kind(), sender.serverLevel(), e.getKey(), e.getValue());
                if (refusal != null) {
                    sender.displayClientMessage(Component.literal(refusal), true);
                    continue;
                }
                out.add(intent(e.getKey(), OrderChannel.FORMATION, "Formation: " + p.kind().displayName(), null,
                        new SetFormationPacket(List.of(e.getKey()), p.kind()), GroupIntent.Preview.NONE));
            }
        } else if (packet instanceof CustomFormationPacket p) {
            planCustom(p, groups, out);
        } else if (packet instanceof RotateFormationPacket p) {
            if (Math.abs(p.deltaDegrees()) < 0.25F || !Float.isFinite(p.deltaDegrees())) return out;
            Long tick = TRANSLATED_TICK.get(sender.getUUID());
            Map<UUID, Vec3> deltas = tick != null && tick == sender.serverLevel().getGameTime()
                    ? TRANSLATED.getOrDefault(sender.getUUID(), Map.of()) : Map.of();
            double x = 0.0D, y = 0.0D, z = 0.0D;
            for (Map.Entry<UUID, List<AbstractRecruitEntity>> e : groups.entrySet()) {
                Vec3 c = center(e.getValue()).add(deltas.getOrDefault(e.getKey(), Vec3.ZERO));
                x += c.x; y += c.y; z += c.z;
            }
            double inv = 1.0D / groups.size();
            Vec3 pivot = new Vec3(x * inv, y * inv, z * inv);
            for (UUID id : groups.keySet()) out.add(new RotateIntent(id, p.deltaDegrees(), pivot));
        } else if (packet instanceof FormationSpacingPacket p) {
            for (UUID id : groups.keySet())
                out.add(intent(id, OrderChannel.SPACING, p.loose() ? "Loose spacing" : "Close spacing", null,
                        new FormationSpacingPacket(List.of(id), p.loose()), GroupIntent.Preview.NONE));
        } else if (packet instanceof FireControlPacket p) {
            String label = switch (p.mode()) {
                case HOLD_FIRE -> "Hold fire";
                case FIRE_AT_WILL -> "Fire at will";
                case CEASE_FIRE -> "Cease fire";
            };
            for (UUID id : groups.keySet())
                out.add(intent(id, OrderChannel.FIRE, label, null, new FireControlPacket(List.of(id), p.mode()), GroupIntent.Preview.NONE));
        } else if (packet instanceof MovementPacePacket p) {
            for (UUID id : groups.keySet())
                out.add(intent(id, OrderChannel.PACE, p.running() ? "Run" : "Walk", null,
                        new MovementPacePacket(List.of(id), p.running()), GroupIntent.Preview.NONE));
        } else if (packet instanceof TacticsControlPacket p) {
            OrderChannel channel;
            String label;
            Order order = null;
            switch (p.action()) {
                case SKIRMISH_ON -> { channel = OrderChannel.SKIRMISH; label = "Skirmish"; }
                case SKIRMISH_OFF -> { channel = OrderChannel.SKIRMISH; label = "Stop skirmishing"; }
                case MOUNT -> { channel = OrderChannel.MOUNT; label = "Mount"; }
                case DISMOUNT -> { channel = OrderChannel.MOUNT; label = "Dismount"; }
                default -> { channel = OrderChannel.MOVEMENT; label = "Withdraw"; order = Order.WITHDRAW; }
            }
            for (UUID id : groups.keySet())
                out.add(intent(id, channel, label, order, new TacticsControlPacket(List.of(id), p.action()), GroupIntent.Preview.NONE));
        } else if (packet instanceof StrategicFirePacket p) {
            if (p.target() == null || !finite(p.target())) return out;
            for (UUID id : groups.keySet())
                out.add(intent(id, OrderChannel.MOVEMENT, "Bombard", null,
                        new StrategicFirePacket(List.of(id), p.targetBlock(), p.target()), GroupIntent.Preview.target(p.target())));
        } else if (packet instanceof ArmyPresetPacket p) {
            Map<UUID, ArmyPresetPacket.Planned> planned = ArmyPresetPacket.plan(p, sender);
            if (planned.isEmpty()) {
                sender.displayClientMessage(Component.literal("Could not plan that army preset."), true);
                return out;
            }
            for (Map.Entry<UUID, ArmyPresetPacket.Planned> e : planned.entrySet())
                out.add(new PresetIntent(e.getKey(), p.preset().displayName(), e.getValue()));
        } else if (packet instanceof AggroStancePacket p) {
            for (UUID id : groups.keySet())
                out.add(intent(id, OrderChannel.STANCE, AggroStancePacket.label(p.state()), null,
                        new AggroStancePacket(List.of(id), p.state()), GroupIntent.Preview.NONE));
        }
        return out;
    }

    private static PacketIntent intent(UUID id, OrderChannel channel, String label, Order order, Record packet, GroupIntent.Preview preview) {
        return new PacketIntent(id, channel, label, order, packet, preview);
    }

    /** Each regiment's destination: the army keeps its current arrangement around the target. */
    private static Map<UUID, Vec3> translated(Map<UUID, List<AbstractRecruitEntity>> groups, Vec3 target) {
        Map<UUID, Vec3> result = new java.util.LinkedHashMap<>();
        if (target == null || !finite(target)) return result;
        List<UUID> ids = new ArrayList<>(groups.keySet());
        if (ids.size() == 1) {
            result.put(ids.get(0), target);
            return result;
        }
        List<FormationPreservationMath.Point> centers = new ArrayList<>(ids.size());
        for (UUID id : ids) {
            Vec3 c = center(groups.get(id));
            centers.add(new FormationPreservationMath.Point(c.x, c.z));
        }
        List<FormationPreservationMath.Point> moved = FormationPreservationMath.translateGroupCenters(
                centers, new FormationPreservationMath.Point(target.x, target.z));
        for (int i = 0; i < ids.size() && i < moved.size(); i++) {
            result.put(ids.get(i), new Vec3(moved.get(i).x(), target.y, moved.get(i).z()));
        }
        return result;
    }

    /** One shared frontage, divided once into ordered segments; each regiment gets its own sub-line. */
    private static void planFrontage(FrontageGroupsPacket p, Map<UUID, List<AbstractRecruitEntity>> groups, List<GroupIntent> out) {
        if (p.start() == null || p.end() == null || !finite(p.start()) || !finite(p.end())) return;
        double dx = p.end().x - p.start().x;
        double dz = p.end().z - p.start().z;
        double width = Math.sqrt(dx * dx + dz * dz);
        if (groups.size() == 1 || width < FrontageMath.MIN_FRONTAGE) {
            for (UUID id : groups.keySet())
                out.add(intent(id, OrderChannel.MOVEMENT, "Frontage", Order.MOVE,
                        new FrontageGroupsPacket(List.of(id), p.start(), p.end()), GroupIntent.Preview.line(p.start(), p.end())));
            return;
        }
        double lineX = dx / width;
        double lineZ = dz / width;
        List<UUID> ordered = new ArrayList<>(groups.keySet());
        ordered.sort(Comparator.comparingDouble((UUID id) -> {
            Vec3 c = center(groups.get(id));
            return c.x * lineX + c.z * lineZ;
        }));
        List<Integer> counts = new ArrayList<>();
        for (UUID id : ordered) counts.add(groups.get(id).size());
        List<FrontageMath.GroupSegment> segments = FrontageMath.split(counts, width);
        if (segments.size() != ordered.size()) return;
        double midX = (p.start().x + p.end().x) * 0.5D;
        double midY = (p.start().y + p.end().y) * 0.5D;
        double midZ = (p.start().z + p.end().z) * 0.5D;
        for (int i = 0; i < ordered.size(); i++) {
            FrontageMath.GroupSegment segment = segments.get(i);
            double half = Math.max(FrontageMath.MIN_FRONTAGE, segment.allocatedWidth()) * 0.5D;
            double cx = midX + lineX * segment.centerOffset();
            double cz = midZ + lineZ * segment.centerOffset();
            Vec3 a = new Vec3(cx - lineX * half, midY, cz - lineZ * half);
            Vec3 b = new Vec3(cx + lineX * half, midY, cz + lineZ * half);
            UUID id = ordered.get(i);
            out.add(intent(id, OrderChannel.MOVEMENT, "Frontage", Order.MOVE,
                    new FrontageGroupsPacket(List.of(id), a, b), GroupIntent.Preview.line(a, b)));
        }
    }

    /** The route is followed by every regiment at its own offset from the army centre. */
    private static void planRoute(RouteGroupsPacket p, Map<UUID, List<AbstractRecruitEntity>> groups, List<GroupIntent> out) {
        if (p.waypoints() == null || p.waypoints().isEmpty()) return;
        double ax = 0.0D, az = 0.0D;
        Map<UUID, Vec3> centers = new HashMap<>();
        for (Map.Entry<UUID, List<AbstractRecruitEntity>> e : groups.entrySet()) {
            Vec3 c = center(e.getValue());
            centers.put(e.getKey(), c);
            ax += c.x;
            az += c.z;
        }
        ax /= groups.size();
        az /= groups.size();
        BlockPos last = p.waypoints().get(p.waypoints().size() - 1);
        for (UUID id : groups.keySet()) {
            Vec3 c = centers.get(id);
            int ox = groups.size() == 1 ? 0 : (int) Math.round(c.x - ax);
            int oz = groups.size() == 1 ? 0 : (int) Math.round(c.z - az);
            List<BlockPos> shifted = new ArrayList<>(p.waypoints().size());
            for (BlockPos pos : p.waypoints()) shifted.add(pos.offset(ox, 0, oz));
            BlockPos end = last.offset(ox, 0, oz);
            out.add(intent(id, OrderChannel.MOVEMENT, "Route", Order.MOVE, new RouteGroupsPacket(List.of(id), shifted),
                    GroupIntent.Preview.point(new Vec3(end.getX() + 0.5D, end.getY(), end.getZ() + 0.5D))));
        }
    }

    /** One drawn stroke, apportioned once by troop count along its length. */
    private static void planCustom(CustomFormationPacket p, Map<UUID, List<AbstractRecruitEntity>> groups, List<GroupIntent> out) {
        if (p.stroke() == null || p.stroke().size() < 2) return;
        for (Vec3 point : p.stroke()) if (!finite(point)) return;
        if (groups.size() == 1) {
            UUID id = groups.keySet().iterator().next();
            out.add(intent(id, OrderChannel.MOVEMENT, "Custom formation", Order.MOVE, p.groupIds().size() == 1 ? p
                    : new CustomFormationPacket(List.of(id), p.stroke(), p.ranks()), customPreview(p.stroke())));
            return;
        }
        List<CustomFormationMath.Point> path = new ArrayList<>();
        double y = 0.0D;
        for (Vec3 point : p.stroke()) {
            path.add(new CustomFormationMath.Point(point.x, point.z));
            y += point.y;
        }
        y /= p.stroke().size();
        path = CustomFormationMath.smooth(CustomFormationMath.sanitize(path), 1);
        double length = CustomFormationMath.length(path);
        if (path.size() < 2 || length < CustomFormationMath.MIN_STROKE_LENGTH) return;
        CustomFormationMath.Point first = path.get(0);
        CustomFormationMath.Point last = path.get(path.size() - 1);
        double ox = last.x() - first.x(), oz = last.z() - first.z();
        double ol = Math.hypot(ox, oz);
        if (ol < 0.25D) { ox = 1.0D; oz = 0.0D; ol = 1.0D; }
        final double sx = ox / ol, sz = oz / ol;
        List<UUID> ordered = new ArrayList<>(groups.keySet());
        ordered.sort(Comparator.comparingDouble((UUID id) -> {
            Vec3 c = center(groups.get(id));
            return c.x * sx + c.z * sz;
        }).thenComparing(UUID::toString));
        List<Integer> counts = new ArrayList<>();
        for (UUID id : ordered) counts.add(groups.get(id).size());
        List<CustomFormationMath.PathRange> ranges = CustomFormationMath.splitByCounts(counts, length);
        if (ranges.size() != ordered.size()) return;
        for (int i = 0; i < ordered.size(); i++) {
            CustomFormationMath.PathRange range = ranges.get(i);
            double start = range.startDistance();
            double end = range.endDistance();
            if (end - start < CustomFormationMath.MIN_STROKE_LENGTH) {
                double mid = (start + end) * 0.5D;
                start = Math.max(0.0D, mid - CustomFormationMath.MIN_STROKE_LENGTH * 0.5D - 0.05D);
                end = Math.min(length, start + CustomFormationMath.MIN_STROKE_LENGTH + 0.1D);
            }
            int samples = Math.max(2, Math.min(24, (int) Math.ceil((end - start) / 1.5D) + 1));
            List<Vec3> sub = new ArrayList<>(samples);
            for (int k = 0; k < samples; k++) {
                CustomFormationMath.Sample s = CustomFormationMath.sample(path, start + (end - start) * k / (samples - 1));
                sub.add(new Vec3(s.point().x(), y, s.point().z()));
            }
            UUID id = ordered.get(i);
            out.add(intent(id, OrderChannel.MOVEMENT, "Custom formation", Order.MOVE,
                    new CustomFormationPacket(List.of(id), sub, p.ranks()), customPreview(sub)));
        }
    }

    private static GroupIntent.Preview customPreview(List<Vec3> stroke) {
        return GroupIntent.Preview.line(stroke.get(0), stroke.get(stroke.size() - 1));
    }

    private static Vec3 center(List<AbstractRecruitEntity> recruits) {
        double x = 0.0D, y = 0.0D, z = 0.0D;
        int n = 0;
        for (AbstractRecruitEntity recruit : recruits) {
            if (recruit == null || !recruit.isAlive()) continue;
            Entity e = recruit.getVehicle() == null ? recruit : recruit.getVehicle();
            x += e.getX(); y += e.getY(); z += e.getZ(); n++;
        }
        return n == 0 ? Vec3.ZERO : new Vec3(x / n, y / n, z / n);
    }

    private static boolean finite(Vec3 v) {
        return Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z);
    }
}
