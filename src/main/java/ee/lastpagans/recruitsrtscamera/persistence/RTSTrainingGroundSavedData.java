package ee.lastpagans.recruitsrtscamera.persistence;

import ee.lastpagans.recruitsrtscamera.api.training.TrainingActivity;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingGroundLease;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Standalone, administrator-defined training grounds and camps (used when no settlement
 * provider is present, or alongside it). Server thread only.
 */
public final class RTSTrainingGroundSavedData extends SavedData {
    private static final String NAME = "recruits_rts_camera_training_grounds";
    public static final int MAX_GROUNDS = 256;
    private final Map<String, Ground> grounds = new LinkedHashMap<>();

    public record Ground(String id, String dimension, TrainingGroundLease.Region region, int capacity,
                         Set<TrainingActivity> activities) {
        public Ground {
            activities = activities == null || activities.isEmpty() ? Set.of(TrainingActivity.DRILL, TrainingActivity.REST)
                    : Set.copyOf(activities);
        }
    }

    public static RTSTrainingGroundSavedData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(
                RTSTrainingGroundSavedData::load, RTSTrainingGroundSavedData::new, NAME);
    }

    public List<Ground> grounds() { return new ArrayList<>(grounds.values()); }
    public Ground ground(String id) { return grounds.get(id); }

    public boolean define(Ground ground) {
        if (ground == null || (!grounds.containsKey(ground.id()) && grounds.size() >= MAX_GROUNDS)) return false;
        grounds.put(ground.id(), ground);
        setDirty();
        return true;
    }

    public boolean remove(String id) {
        boolean removed = grounds.remove(id) != null;
        if (removed) setDirty();
        return removed;
    }

    public static RTSTrainingGroundSavedData load(CompoundTag root) {
        RTSTrainingGroundSavedData data = new RTSTrainingGroundSavedData();
        for (Tag raw : root.getList("grounds", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            Set<TrainingActivity> activities = EnumSet.noneOf(TrainingActivity.class);
            if (t.getBoolean("drill")) activities.add(TrainingActivity.DRILL);
            if (t.getBoolean("rest")) activities.add(TrainingActivity.REST);
            int[] r = t.getIntArray("region");
            if (r.length != 6 || t.getString("id").isEmpty()) continue;
            data.grounds.put(t.getString("id"), new Ground(t.getString("id"), t.getString("dimension"),
                    new TrainingGroundLease.Region(r[0], r[1], r[2], r[3], r[4], r[5]), Math.max(1, t.getInt("capacity")), activities));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag root) {
        ListTag list = new ListTag();
        for (Ground g : grounds.values()) {
            CompoundTag t = new CompoundTag();
            t.putString("id", g.id());
            t.putString("dimension", g.dimension());
            TrainingGroundLease.Region r = g.region();
            t.putIntArray("region", new int[]{r.minX(), r.minY(), r.minZ(), r.maxX(), r.maxY(), r.maxZ()});
            t.putInt("capacity", g.capacity());
            t.putBoolean("drill", g.activities().contains(TrainingActivity.DRILL));
            t.putBoolean("rest", g.activities().contains(TrainingActivity.REST));
            list.add(t);
        }
        root.put("grounds", list);
        return root;
    }
}
