package ee.lastpagans.recruitsrtscamera.persistence;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;

import net.minecraft.server.MinecraftServer;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pending tactical escapes, including members whose chunks are currently unloaded.
 *
 * <p>Ownership: only the server thread mutates this data. Reads ({@link #member},
 * {@link #containsGroup}, {@link #group}) are safe from any thread because routing checks run
 * inside Recruit target searches and goal ticks that performance mods may execute on worker
 * threads. Off-thread callers never touch {@code DimensionDataStorage}; they read the instance
 * cached by the last server-thread lookup.</p>
 */
public final class RTSRoutingSavedData extends SavedData {
    private static final String NAME = "recruits_rts_camera_routing";
    private static volatile Cached cached;
    private static final RTSRoutingSavedData EMPTY = new RTSRoutingSavedData();
    private final Map<UUID, Rout> groups = new ConcurrentHashMap<>();
    private final Map<UUID, Rout> members = new ConcurrentHashMap<>();

    public static RTSRoutingSavedData get(ServerLevel level) {
        MinecraftServer server = level.getServer();
        Cached current = cached;
        if (current != null && current.server == server) return current.data;
        if (!server.isSameThread()) {
            // DimensionDataStorage is a plain HashMap: never load from a worker thread. Until the
            // server thread has resolved the data once, nothing can be routing anyway.
            return EMPTY;
        }
        RTSRoutingSavedData data = server.overworld().getDataStorage().computeIfAbsent(
                RTSRoutingSavedData::load, RTSRoutingSavedData::new, NAME);
        cached = new Cached(server, data);
        return data;
    }

    /** Called on server stop so a later integrated-server world never sees stale routes. */
    public static void forget() {
        cached = null;
    }

    private static volatile boolean ownershipWarned;

    /**
     * The backing collections are concurrent, so a stray off-thread write cannot corrupt them,
     * but it still breaks ordering guarantees. Report the first offender loudly instead of
     * crashing a live battle; every known caller is routed through ServerThreadGate.
     */
    private static void requireOwner() {
        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server != null && !server.isSameThread() && !ownershipWarned) {
            ownershipWarned = true;
            ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod.LOGGER.error(
                    "RTS routing data mutated off the server thread; please report this stack trace",
                    new IllegalStateException(Thread.currentThread().getName()));
        }
    }

    public Rout member(UUID id) { return members.get(id); }
    public boolean containsGroup(UUID id) { return groups.containsKey(id); }
    public Rout group(UUID id) { return groups.get(id); }
    public Collection<Rout> groups() { return Set.copyOf(groups.values()); }

    public Rout begin(UUID groupId, UUID ownerId, Collection<UUID> ids, Vec3 direction) {
        return begin(groupId, ownerId, ids, direction, false);
    }

    /** @param voluntary true for an ordered withdrawal, false for an involuntary rout */
    public Rout begin(UUID groupId, UUID ownerId, Collection<UUID> ids, Vec3 direction, boolean voluntary) {
        if (this == EMPTY) return null;
        requireOwner();
        Rout rout = groups.computeIfAbsent(groupId, id -> new Rout(id, ownerId, direction));
        if (!voluntary) rout.voluntary = false; // a rout always overrides an orderly withdrawal
        else if (rout.members.isEmpty()) rout.voluntary = true;
        for (UUID id : ids) {
            if (id == null) continue;
            rout.members.add(id);
            members.put(id, rout);
        }
        setDirty();
        return rout;
    }

    public void removeMember(UUID id) {
        if (this == EMPTY) return;
        requireOwner();
        Rout rout = members.remove(id);
        if (rout == null) return;
        rout.members.remove(id);
        if (rout.members.isEmpty()) groups.remove(rout.groupId);
        setDirty();
    }

    public void beginRally(UUID groupId, Vec3 center, long gameTime) {
        requireOwner();
        Rout rout = groups.get(groupId);
        if (rout == null) return;
        rout.rallying = true;
        rout.rallyCenter = center;
        rout.rallyStarted = gameTime;
        setDirty();
    }

    public Set<UUID> finishGroup(UUID groupId) {
        requireOwner();
        Rout rout = groups.remove(groupId);
        if (rout == null) return Set.of();
        Set<UUID> finished = rout.members();
        for (UUID member : finished) members.remove(member, rout);
        setDirty();
        return finished;
    }

    public void escalate(UUID groupId) {
        requireOwner();
        Rout rout = groups.get(groupId);
        if (rout != null && rout.voluntary) {
            rout.escalate();
            setDirty();
        }
    }

    public static RTSRoutingSavedData load(CompoundTag root) {
        RTSRoutingSavedData data = new RTSRoutingSavedData();
        for (Tag tag : root.getList("groups", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) tag;
            if (!row.hasUUID("group") || !row.hasUUID("owner")) continue;
            Set<UUID> ids = new LinkedHashSet<>();
            for (Tag entry : row.getList("members", Tag.TAG_COMPOUND)) {
                CompoundTag member = (CompoundTag) entry;
                if (member.hasUUID("id")) ids.add(member.getUUID("id"));
            }
            if (!ids.isEmpty()) {
                Rout rout = data.begin(row.getUUID("group"), row.getUUID("owner"), ids,
                        new Vec3(row.getDouble("dx"), 0.0D, row.getDouble("dz")));
                rout.rallying = row.getBoolean("rallying");
                rout.rallyCenter = new Vec3(row.getDouble("rx"), row.getDouble("ry"), row.getDouble("rz"));
                rout.rallyStarted = row.getLong("rallyStarted");
                rout.voluntary = row.getBoolean("voluntary");
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag root) {
        ListTag list = new ListTag();
        for (Rout rout : groups.values()) {
            CompoundTag row = new CompoundTag();
            row.putUUID("group", rout.groupId);
            row.putUUID("owner", rout.ownerId);
            row.putDouble("dx", rout.direction.x);
            row.putDouble("dz", rout.direction.z);
            row.putBoolean("rallying", rout.rallying);
            row.putDouble("rx", rout.rallyCenter.x);
            row.putDouble("ry", rout.rallyCenter.y);
            row.putDouble("rz", rout.rallyCenter.z);
            row.putLong("rallyStarted", rout.rallyStarted);
            row.putBoolean("voluntary", rout.voluntary);
            ListTag ids = new ListTag();
            for (UUID id : rout.members()) {
                CompoundTag member = new CompoundTag();
                member.putUUID("id", id);
                ids.add(member);
            }
            row.put("members", ids);
            list.add(row);
        }
        root.put("groups", list);
        return root;
    }

    public static final class Rout {
        public final UUID groupId;
        public final UUID ownerId;
        public final Vec3 direction;
        private final Set<UUID> members = Collections.synchronizedSet(new LinkedHashSet<>());
        public volatile boolean rallying;
        public volatile Vec3 rallyCenter = Vec3.ZERO;
        public volatile long rallyStarted;
        /** Ordered withdrawal (rallies without desertion) rather than an involuntary rout. */
        public volatile boolean voluntary;

        /** An orderly withdrawal broke into a real rout. */
        public void escalate() { voluntary = false; }

        public Set<UUID> members() {
            synchronized (members) {
                return Set.copyOf(members);
            }
        }

        private Rout(UUID groupId, UUID ownerId, Vec3 direction) {
            this.groupId = groupId;
            this.ownerId = ownerId;
            this.direction = direction;
        }
    }

    private record Cached(MinecraftServer server, RTSRoutingSavedData data) { }
}
