package ee.lastpagans.recruitsrtscamera.command;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.world.RecruitsGroup;
import com.talhanation.recruits.world.RecruitsGroupsSaveData;
import ee.lastpagans.recruitsrtscamera.battle.OfficerService;
import ee.lastpagans.recruitsrtscamera.runtime.RecruitSpatialIndex;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

/** Server-resolved regiment identity, display name and representative position. */
public final class GroupLookup {
    private GroupLookup() { }

    public static RecruitsGroup find(ServerLevel level, UUID groupId) {
        if (level == null || groupId == null) return null;
        for (RecruitsGroup group : RecruitsGroupsSaveData.get(level).getAllGroups()) {
            if (group != null && groupId.equals(group.getUUID())) return group;
        }
        return null;
    }

    public static boolean ownedBy(RecruitsGroup group, UUID ownerId) {
        return group != null && !group.removed && ownerId != null && ownerId.equals(group.getPlayerUUID());
    }

    /** The regiment's own name, characters preserved; a neutral fallback when it has none. */
    public static String name(RecruitsGroup group) {
        String name = group == null ? null : group.getName();
        if (name == null || name.isBlank()) return "Regiment";
        return name.length() > 48 ? name.substring(0, 48) : name;
    }

    public static String name(ServerLevel level, UUID groupId) {
        return name(find(level, groupId));
    }

    /**
     * Where a message to or from the regiment is delivered: the assigned officer when he is
     * serving with his men, otherwise the centre of the loaded members. Null when nothing of
     * the regiment is loaded (never force-loads).
     */
    public static Vec3 representative(ServerLevel level, UUID groupId, UUID ownerId) {
        Entity officer = OfficerService.officer(level, groupId, ownerId);
        if (officer != null) return officer.position();
        List<AbstractRecruitEntity> members = RecruitSpatialIndex.group(level, groupId);
        double x = 0.0D, y = 0.0D, z = 0.0D;
        int n = 0;
        for (AbstractRecruitEntity recruit : members) {
            if (!recruit.isAlive() || recruit.isRemoved()) continue;
            x += recruit.getX();
            y += recruit.getY();
            z += recruit.getZ();
            n++;
        }
        return n == 0 ? null : new Vec3(x / n, y / n, z / n);
    }
}
