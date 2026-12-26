package ee.lastpagans.recruitsrtscamera.regiment;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * One regiment's current battle: committed strength, verified losses (each soldier once),
 * whether it has broken, and the distinct soldiers who genuinely fought. Pure data; persisted by
 * {@code RTSBattleSavedData} so unloads, logouts and restarts neither create nor erase shock.
 *
 * <p>Losses are recorded only from verified death events, never from changes in loaded entity
 * count, native group size, transfers or reinforcements. Reinforcements raise the committed
 * strength but can never erase losses already felt: only the positive increment of the casualty
 * curve is ever applied.</p>
 */
public final class BattleRecord {
    public static final int MAX_TRACKED = 4096;

    public final long battleId;
    private int committed;
    private int losses;
    private double credited;
    private boolean routed;
    private int routEpisodes;
    private int rallyFloors;
    private long lastActivity;
    private int hostileExchanges;
    private final Set<UUID> dead = new LinkedHashSet<>();
    private final Map<UUID, TrainingMath.Role> participants = new java.util.LinkedHashMap<>();
    private final transient MoraleMath.RapidLosses rapid = new MoraleMath.RapidLosses();

    public BattleRecord(long battleId, int committed, long now) {
        this.battleId = battleId;
        this.committed = Math.max(1, committed);
        this.lastActivity = now;
    }

    /** Shock produced by one verified death (0 if this soldier was already counted). */
    public double recordLoss(UUID soldier, long now, double scale) {
        if (soldier == null || dead.contains(soldier)) return 0.0D;
        if (dead.size() >= MAX_TRACKED) return 0.0D;
        dead.add(soldier);
        int before = losses;
        losses++;
        lastActivity = now;
        double curve = MoraleMath.casualtyIncrement(before, losses, committed);
        credited += curve;
        double premium = rapid.record(now, committed);
        return Math.max(0.0D, (curve + premium) * Math.max(0.0D, scale));
    }

    /** Keep committed strength at least the strength actually engaged (current + already lost). */
    public void reconcileStrength(int currentStrength) {
        committed = Math.max(committed, Math.max(0, currentStrength) + losses);
    }

    public void touch(long now) { lastActivity = Math.max(lastActivity, now); }

    public void exchange() { hostileExchanges = Math.min(1_000_000, hostileExchanges + 1); }

    /** A soldier who genuinely fought (dealt or received hostile damage) during this battle. */
    public void participant(UUID soldier, TrainingMath.Role role) {
        if (soldier == null || role == null || participants.size() >= MAX_TRACKED) return;
        participants.putIfAbsent(soldier, role);
    }

    public boolean markRouted() {
        boolean first = !routed;
        routed = true;
        routEpisodes++;
        return first;
    }

    /** Once per rout episode: may this rally restore the minimum controllable confidence? */
    public boolean claimRallyFloor() {
        if (rallyFloors >= routEpisodes) return false;
        rallyFloors++;
        return true;
    }

    public int committed() { return committed; }
    public int losses() { return losses; }
    public double credited() { return credited; }
    public boolean routed() { return routed; }
    public int routEpisodes() { return routEpisodes; }
    public int rallyFloors() { return rallyFloors; }
    public long lastActivity() { return lastActivity; }
    public int hostileExchanges() { return hostileExchanges; }
    public Collection<UUID> dead() { return List.copyOf(dead); }
    public Map<UUID, TrainingMath.Role> participants() { return Map.copyOf(participants); }

    public Map<TrainingMath.Role, Integer> participantRoles() {
        EnumMap<TrainingMath.Role, Integer> roles = new EnumMap<>(TrainingMath.Role.class);
        for (TrainingMath.Role role : participants.values()) roles.merge(role, 1, Integer::sum);
        return roles;
    }

    public double lossFraction() { return losses / (double) Math.max(1, committed); }

    /** Restore persisted state (persistence only). */
    public static BattleRecord restore(long battleId, int committed, int losses, double credited, boolean routed,
                                       int routEpisodes, int rallyFloors, long lastActivity, int exchanges,
                                       Collection<UUID> dead, Map<UUID, TrainingMath.Role> participants) {
        BattleRecord record = new BattleRecord(battleId, committed, lastActivity);
        record.losses = Math.max(0, losses);
        record.credited = Double.isFinite(credited) ? Math.max(0.0D, credited) : 0.0D;
        record.routed = routed;
        record.routEpisodes = Math.max(0, routEpisodes);
        record.rallyFloors = Math.max(0, Math.min(record.routEpisodes, rallyFloors));
        record.hostileExchanges = Math.max(0, exchanges);
        if (dead != null) for (UUID id : dead) if (record.dead.size() < MAX_TRACKED && id != null) record.dead.add(id);
        if (participants != null) participants.forEach(record::participant);
        record.committed = Math.max(record.committed, record.losses);
        return record;
    }

    public List<UUID> deadList() { return new ArrayList<>(dead); }
}
