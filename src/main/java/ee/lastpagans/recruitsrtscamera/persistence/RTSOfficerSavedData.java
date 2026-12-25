package ee.lastpagans.recruitsrtscamera.persistence;

import ee.lastpagans.recruitsrtscamera.api.officer.MilitaryDomain;
import ee.lastpagans.recruitsrtscamera.api.officer.OfficerServiceSummary;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Officer assignments (one primary training officer per regiment, one regiment per officer) and
 * the bounded outbox of undelivered officer service summaries. Server thread only.
 *
 * <p>This is not dynasty data. Officers' personal expertise lives on the Commander Recruit
 * entity itself; this store only remembers who trains which regiment and which RTS-owned
 * service facts are still waiting for a provider acknowledgement.</p>
 */
public final class RTSOfficerSavedData extends SavedData {
    private static final String NAME = "recruits_rts_camera_officers";
    private static final int SCHEMA = 1;
    public static final int OUTBOX_LIMIT = 64;

    private final Map<UUID, UUID> officerByGroup = new HashMap<>();
    private final Map<UUID, UUID> groupByOfficer = new HashMap<>();
    private final List<OfficerServiceSummary> outbox = new ArrayList<>();

    public static RTSOfficerSavedData get(ServerLevel level) {
        ServerLevel storage = level.getServer() != null ? level.getServer().overworld() : level;
        return storage.getDataStorage().computeIfAbsent(RTSOfficerSavedData::load, RTSOfficerSavedData::new, NAME);
    }

    public UUID officer(UUID groupId) { return groupId == null ? null : officerByGroup.get(groupId); }
    public UUID groupOf(UUID officerId) { return officerId == null ? null : groupByOfficer.get(officerId); }
    public Map<UUID, UUID> assignments() { return Map.copyOf(officerByGroup); }

    /** Assign, moving the officer off any previous regiment. Never two regiments per officer. */
    public void assign(UUID groupId, UUID officerId) {
        if (groupId == null || officerId == null) return;
        if (officerId.equals(officerByGroup.get(groupId))) return;
        clearGroup(groupId);
        UUID previous = groupByOfficer.remove(officerId);
        if (previous != null) officerByGroup.remove(previous);
        officerByGroup.put(groupId, officerId);
        groupByOfficer.put(officerId, groupId);
        setDirty();
    }

    public void clearGroup(UUID groupId) {
        UUID officer = officerByGroup.remove(groupId);
        if (officer != null) {
            groupByOfficer.remove(officer);
            setDirty();
        }
    }

    public void clearOfficer(UUID officerId) {
        UUID group = groupByOfficer.remove(officerId);
        if (group != null) {
            officerByGroup.remove(group);
            setDirty();
        }
    }

    public List<OfficerServiceSummary> outbox() { return List.copyOf(outbox); }
    public boolean outboxFull() { return outbox.size() >= OUTBOX_LIMIT; }

    public boolean enqueue(OfficerServiceSummary summary) {
        if (summary == null || outboxFull()) return false;
        for (OfficerServiceSummary existing : outbox) if (existing.summaryId().equals(summary.summaryId())) return false;
        outbox.add(summary);
        setDirty();
        return true;
    }

    public void acknowledge(List<UUID> ids) {
        if (ids == null || ids.isEmpty()) return;
        if (outbox.removeIf(summary -> ids.contains(summary.summaryId()))) setDirty();
    }

    public static RTSOfficerSavedData load(CompoundTag root) {
        RTSOfficerSavedData data = new RTSOfficerSavedData();
        if (root.getInt("v") > SCHEMA) return data; // newer format: start empty rather than misread
        for (Tag raw : root.getList("assignments", Tag.TAG_COMPOUND)) {
            CompoundTag tag = (CompoundTag) raw;
            if (!tag.hasUUID("group") || !tag.hasUUID("officer")) continue;
            UUID group = tag.getUUID("group"), officer = tag.getUUID("officer");
            if (data.groupByOfficer.containsKey(officer)) continue; // never two regiments per officer
            data.officerByGroup.put(group, officer);
            data.groupByOfficer.put(officer, group);
        }
        for (Tag raw : root.getList("outbox", Tag.TAG_COMPOUND)) {
            if (data.outbox.size() >= OUTBOX_LIMIT) break;
            try {
                CompoundTag tag = (CompoundTag) raw;
                data.outbox.add(new OfficerServiceSummary(tag.getUUID("id"), tag.getString("officer"),
                        tag.getUUID("recruit"), tag.getLong("seq"), tag.getDouble("minutes"),
                        domains(tag.getCompound("expertise")), domains(tag.getCompound("gained"))));
            } catch (RuntimeException ignored) { /* damaged entry: drop it, keep the rest */ }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag root) {
        root.putInt("v", SCHEMA);
        ListTag assignments = new ListTag();
        officerByGroup.forEach((group, officer) -> {
            CompoundTag tag = new CompoundTag();
            tag.putUUID("group", group);
            tag.putUUID("officer", officer);
            assignments.add(tag);
        });
        root.put("assignments", assignments);
        ListTag pending = new ListTag();
        for (OfficerServiceSummary summary : outbox) {
            CompoundTag tag = new CompoundTag();
            tag.putUUID("id", summary.summaryId());
            tag.putString("officer", summary.externalOfficerId());
            tag.putUUID("recruit", summary.recruitUuid());
            tag.putLong("seq", summary.sequence());
            tag.putDouble("minutes", summary.serviceMinutes());
            tag.put("expertise", domains(summary.expertise()));
            tag.put("gained", domains(summary.expertiseGained()));
            pending.add(tag);
        }
        root.put("outbox", pending);
        return root;
    }

    public static CompoundTag domains(Map<MilitaryDomain, Double> values) {
        CompoundTag tag = new CompoundTag();
        if (values != null) values.forEach((domain, value) -> {
            if (domain != null && value != null && Double.isFinite(value)) tag.putDouble(domain.key(), value);
        });
        return tag;
    }

    public static Map<MilitaryDomain, Double> domains(CompoundTag tag) {
        EnumMap<MilitaryDomain, Double> values = new EnumMap<>(MilitaryDomain.class);
        for (MilitaryDomain domain : MilitaryDomain.values()) {
            if (tag.contains(domain.key(), Tag.TAG_DOUBLE)) {
                double v = tag.getDouble(domain.key());
                if (Double.isFinite(v)) values.put(domain, v);
            }
        }
        return values;
    }
}
