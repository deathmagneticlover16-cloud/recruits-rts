package ee.lastpagans.recruitsrtscamera.persistence;

import ee.lastpagans.recruitsrtscamera.regiment.subtype.RegimentSubtype;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.SubtypeRules;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Regiment subtype metadata, keyed by the native Recruits group UUID, plus each soldier's
 * assigned battle role keyed by recruit UUID. This is not a roster: membership is always the
 * native {@code RecruitsGroup.members} list. Unknown ids load as "not verified", never as a
 * guessed subtype. Schema-versioned; unrelated native data is never touched.
 */
public final class RTSRegimentSubtypeSavedData extends SavedData {
    private static final String DATA_NAME = "recruits_rts_camera_regiment_subtypes";
    public static final int SCHEMA = 1;

    private final Map<UUID, SubtypeRules.GroupType> groups = new HashMap<>();
    private final Map<UUID, SubtypeRules.Role> roles = new HashMap<>();
    private int schema = SCHEMA;
    private boolean migrated;

    public static RTSRegimentSubtypeSavedData get(ServerLevel level) {
        if (level == null) throw new IllegalArgumentException("ServerLevel cannot be null");
        ServerLevel storage = level.getServer() != null && level.getServer().overworld() != null
                ? level.getServer().overworld() : level;
        return storage.getDataStorage().computeIfAbsent(
                RTSRegimentSubtypeSavedData::load, RTSRegimentSubtypeSavedData::new, DATA_NAME);
    }

    public static RTSRegimentSubtypeSavedData load(CompoundTag root) {
        RTSRegimentSubtypeSavedData data = new RTSRegimentSubtypeSavedData();
        data.schema = root.contains("schema") ? root.getInt("schema") : SCHEMA;
        data.migrated = root.getBoolean("migrated");
        for (Tag raw : root.getList("groups", Tag.TAG_COMPOUND)) {
            if (!(raw instanceof CompoundTag entry) || !entry.hasUUID("group")) continue;
            SubtypeRules.State state = SubtypeRules.State.byId(entry.getString("state"));
            RegimentSubtype subtype = RegimentSubtype.byId(entry.getString("subtype"));
            if (state == null) state = SubtypeRules.State.LEGACY_UNRESOLVED;
            if (state == SubtypeRules.State.TYPED && subtype == null) {
                // An id this build does not know: keep the group restricted, never guess.
                state = SubtypeRules.State.LEGACY_UNRESOLVED;
            }
            data.groups.put(entry.getUUID("group"), new SubtypeRules.GroupType(state, subtype, entry.getString("detail")));
        }
        for (Tag raw : root.getList("roles", Tag.TAG_COMPOUND)) {
            if (!(raw instanceof CompoundTag entry) || !entry.hasUUID("recruit")) continue;
            SubtypeRules.Role role = SubtypeRules.Role.fromToken(entry.getString("role"));
            if (role != null) data.roles.put(entry.getUUID("recruit"), role);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag root) {
        root.putInt("schema", SCHEMA);
        root.putInt("subtypeSchema", RegimentSubtype.SCHEMA);
        root.putBoolean("migrated", migrated);
        ListTag list = new ListTag();
        for (Map.Entry<UUID, SubtypeRules.GroupType> group : groups.entrySet()) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("group", group.getKey());
            entry.putString("state", group.getValue().state().id());
            if (group.getValue().subtype() != null) entry.putString("subtype", group.getValue().subtype().id());
            if (!group.getValue().detail().isEmpty()) entry.putString("detail", group.getValue().detail());
            list.add(entry);
        }
        root.put("groups", list);
        ListTag roleList = new ListTag();
        for (Map.Entry<UUID, SubtypeRules.Role> role : roles.entrySet()) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("recruit", role.getKey());
            entry.putString("role", role.getValue().token());
            roleList.add(entry);
        }
        root.put("roles", roleList);
        return root;
    }

    public SubtypeRules.GroupType group(UUID groupId) { return groupId == null ? null : groups.get(groupId); }

    public boolean hasGroup(UUID groupId) { return groupId != null && groups.containsKey(groupId); }

    public void putGroup(UUID groupId, SubtypeRules.GroupType type) {
        if (groupId == null || type == null) return;
        if (!type.equals(groups.put(groupId, type))) setDirty();
    }

    public void removeGroup(UUID groupId) {
        if (groupId != null && groups.remove(groupId) != null) setDirty();
    }

    public SubtypeRules.Role role(UUID recruitId) { return recruitId == null ? null : roles.get(recruitId); }

    public void putRole(UUID recruitId, SubtypeRules.Role role) {
        if (recruitId == null || role == null) return;
        if (!role.equals(roles.put(recruitId, role))) setDirty();
    }

    public void removeRole(UUID recruitId) {
        if (recruitId != null && roles.remove(recruitId) != null) setDirty();
    }

    public Map<UUID, SubtypeRules.GroupType> groups() { return groups; }

    public Map<UUID, SubtypeRules.Role> roles() { return roles; }

    public boolean migrated() { return migrated; }

    public void markMigrated() {
        if (!migrated) {
            migrated = true;
            setDirty();
        }
    }
}
