package ee.lastpagans.recruitsrtscamera.persistence;

import ee.lastpagans.recruitsrtscamera.regiment.BattleRecord;
import ee.lastpagans.recruitsrtscamera.regiment.TrainingMath;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Battle bookkeeping per regiment: committed strength, verified losses (each soldier once),
 * rout episodes and genuine participants. Persisted so unload/reload, owner logout, transfers
 * and restarts neither invent nor erase casualty shock. Server thread only for writes.
 */
public final class RTSBattleSavedData extends SavedData {
    private static final String NAME = "recruits_rts_camera_battles";
    private static final int SCHEMA = 1;
    private static final int MAX_BATTLES = 4096;
    private static volatile Cached cached;
    private static final RTSBattleSavedData EMPTY = new RTSBattleSavedData();
    private final Map<UUID, BattleRecord> battles = new ConcurrentHashMap<>();

    public static RTSBattleSavedData get(ServerLevel level) {
        MinecraftServer server = level.getServer();
        Cached current = cached;
        if (current != null && current.server == server) return current.data;
        if (!server.isSameThread()) return EMPTY;
        RTSBattleSavedData data = server.overworld().getDataStorage().computeIfAbsent(
                RTSBattleSavedData::load, RTSBattleSavedData::new, NAME);
        cached = new Cached(server, data);
        return data;
    }

    public static void forget() { cached = null; }

    public BattleRecord battle(UUID groupId) { return groupId == null ? null : battles.get(groupId); }
    public Collection<UUID> groups() { return List.copyOf(battles.keySet()); }

    /** The current battle of a regiment, created if none exists. */
    public BattleRecord ensure(UUID groupId, int committed, long now) {
        BattleRecord record = battles.get(groupId);
        if (record != null) return record;
        if (battles.size() >= MAX_BATTLES) return null;
        record = new BattleRecord(now, committed, now);
        battles.put(groupId, record);
        setDirty();
        return record;
    }

    public BattleRecord end(UUID groupId) {
        BattleRecord removed = groupId == null ? null : battles.remove(groupId);
        if (removed != null) setDirty();
        return removed;
    }

    public void changed() { setDirty(); }

    public static RTSBattleSavedData load(CompoundTag tag) {
        RTSBattleSavedData data = new RTSBattleSavedData();
        if (tag.getInt("v") > SCHEMA) return data; // newer format: start clean rather than misread
        for (Tag raw : tag.getList("battles", Tag.TAG_COMPOUND)) {
            CompoundTag b = (CompoundTag) raw;
            if (!b.hasUUID("group")) continue;
            List<UUID> dead = new ArrayList<>();
            for (Tag id : b.getList("dead", Tag.TAG_INT_ARRAY)) dead.add(NbtUtils.loadUUID(id));
            Map<UUID, TrainingMath.Role> participants = new LinkedHashMap<>();
            for (Tag p : b.getList("participants", Tag.TAG_COMPOUND)) {
                CompoundTag pt = (CompoundTag) p;
                int role = pt.getInt("role");
                if (pt.hasUUID("id") && role >= 0 && role < TrainingMath.Role.values().length) {
                    participants.put(pt.getUUID("id"), TrainingMath.Role.values()[role]);
                }
            }
            data.battles.put(b.getUUID("group"), BattleRecord.restore(b.getLong("id"), b.getInt("committed"),
                    b.getInt("losses"), b.getDouble("credited"), b.getBoolean("routed"), b.getInt("routs"),
                    b.getInt("floors"), b.getLong("last"), b.getInt("exchanges"), dead, participants));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putInt("v", SCHEMA);
        ListTag list = new ListTag();
        for (Map.Entry<UUID, BattleRecord> entry : battles.entrySet()) {
            BattleRecord r = entry.getValue();
            CompoundTag b = new CompoundTag();
            b.putUUID("group", entry.getKey());
            b.putLong("id", r.battleId);
            b.putInt("committed", r.committed());
            b.putInt("losses", r.losses());
            b.putDouble("credited", r.credited());
            b.putBoolean("routed", r.routed());
            b.putInt("routs", r.routEpisodes());
            b.putInt("floors", r.rallyFloors());
            b.putLong("last", r.lastActivity());
            b.putInt("exchanges", r.hostileExchanges());
            ListTag dead = new ListTag();
            for (UUID id : r.deadList()) dead.add(NbtUtils.createUUID(id));
            b.put("dead", dead);
            ListTag participants = new ListTag();
            r.participants().forEach((id, role) -> {
                CompoundTag p = new CompoundTag();
                p.putUUID("id", id);
                p.putInt("role", role.ordinal());
                participants.add(p);
            });
            b.put("participants", participants);
            list.add(b);
        }
        tag.put("battles", list);
        return tag;
    }

    private record Cached(MinecraftServer server, RTSBattleSavedData data) { }
}
