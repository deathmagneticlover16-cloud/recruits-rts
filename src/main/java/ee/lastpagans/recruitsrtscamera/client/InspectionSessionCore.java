package ee.lastpagans.recruitsrtscamera.client;

import ee.lastpagans.recruitsrtscamera.regiment.InspectionPolicy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Pure state machine behind {@link RegimentInspectionState}: hover resolution, request
 * generation, chunk assembly, refresh cadence and staleness. No Minecraft types, so it is unit
 * tested directly.
 *
 * <p>Rules:</p>
 * <ul>
 *   <li>{@link #hover} is called once per inspector frame with the row under the pointer (or
 *       nulls). A change of group or field bumps the generation and drops every published
 *       entry at once, without waiting for the server.</li>
 *   <li>A report is accepted only for the active group, field and generation. Chunks of one
 *       server sequence are assembled; the entries are published only when every chunk arrived.
 *       The previous complete snapshot stays visible until the next one is complete, so refreshes
 *       never flicker.</li>
 *   <li>If no frame reports a hover for {@link #HOVER_GRACE_MILLIS} (panel hidden, RTS left, a
 *       screen opened), the session ends. Published entries older than {@link #STALE_MILLIS}
 *       are dropped instead of being shown indefinitely.</li>
 * </ul>
 */
public final class InspectionSessionCore {
    public static final long HOVER_GRACE_MILLIS = 150L;
    public static final long REFRESH_MILLIS = 1000L;
    public static final long STALE_MILLIS = 2000L;

    public enum Request { NONE, START, REFRESH, STOP }

    public record Entry(InspectionPolicy.Status status, float value, int flags) { }

    /** What one transition asks the caller to send (at most one request, and the generation it carries). */
    public record Outcome(Request request, UUID group, InspectionPolicy.Field field, int generation, boolean visualsChanged) {
        static final Outcome IDLE = new Outcome(Request.NONE, null, null, 0, false);
    }

    private UUID group;
    private InspectionPolicy.Field field;
    private int generation;
    private long lastHover;
    private long lastRefresh;
    private long lastPublished;
    private Map<UUID, Entry> published = Map.of();

    private int assemblingSequence = -1;
    private int assemblingCount;
    private boolean[] received = new boolean[0];
    private Map<UUID, Entry> assembling = new HashMap<>();

    public UUID group() { return group; }
    public InspectionPolicy.Field field() { return field; }
    public int generation() { return generation; }
    public boolean active() { return group != null && field != null; }
    public Map<UUID, Entry> entries() { return published; }

    /** Resolve the row under the pointer for this frame. */
    public Outcome hover(UUID hoveredGroup, InspectionPolicy.Field hoveredField, long now) {
        if (hoveredGroup == null || hoveredField == null) return end();
        if (hoveredGroup.equals(group) && hoveredField == field) {
            lastHover = now;
            return Outcome.IDLE;
        }
        UUID previousGroup = group;
        InspectionPolicy.Field previousField = field;
        int previousGeneration = generation;
        resetData();
        group = hoveredGroup;
        field = hoveredField;
        generation = (generation + 1) & 0x0FFFFFFF;
        lastHover = now;
        lastRefresh = now;
        if (field.needsMemberSnapshot()) return new Outcome(Request.START, group, field, generation, true);
        // Officer mode needs no member data; stop any earlier subscription.
        boolean hadSubscription = previousGroup != null && previousField != null && previousField.needsMemberSnapshot();
        return new Outcome(hadSubscription ? Request.STOP : Request.NONE, previousGroup, previousField,
                previousGeneration, true);
    }

    /** End the session at once (pointer left, panel hidden, world changed, logout). */
    public Outcome end() {
        if (!active()) return Outcome.IDLE;
        UUID oldGroup = group;
        InspectionPolicy.Field oldField = field;
        int oldGeneration = generation;
        resetData();
        group = null;
        field = null;
        return new Outcome(oldField.needsMemberSnapshot() ? Request.STOP : Request.NONE,
                oldGroup, oldField, oldGeneration, true);
    }

    /** Client tick: hover expiry, staleness and the bounded refresh cadence. */
    public Outcome tick(long now) {
        if (!active()) return Outcome.IDLE;
        if (now - lastHover > HOVER_GRACE_MILLIS) return end();
        boolean visuals = false;
        if (!published.isEmpty() && now - lastPublished > STALE_MILLIS) {
            published = Map.of();
            visuals = true;
        }
        if (field.needsMemberSnapshot() && now - lastRefresh >= REFRESH_MILLIS) {
            lastRefresh = now;
            return new Outcome(Request.REFRESH, group, field, generation, visuals);
        }
        return visuals ? new Outcome(Request.NONE, group, field, generation, true) : Outcome.IDLE;
    }

    /**
     * Offer one report chunk. Returns true when it completed a snapshot and the published
     * entries changed. Stale group, field or generation is ignored.
     */
    public boolean accept(UUID reportGroup, int reportField, int reportGeneration, int sequence,
                          int chunk, int chunkCount, List<Map.Entry<UUID, Entry>> chunkEntries, long now) {
        if (!active() || !field.needsMemberSnapshot() || reportGroup == null || !reportGroup.equals(group)
                || reportField != field.ordinal() || reportGeneration != generation) return false;
        if (chunkCount < 1 || chunk < 0 || chunk >= chunkCount) return false;
        if (sequence != assemblingSequence || chunkCount != assemblingCount) {
            assemblingSequence = sequence;
            assemblingCount = chunkCount;
            received = new boolean[chunkCount];
            assembling = new HashMap<>();
        }
        if (received[chunk]) return false;
        received[chunk] = true;
        for (Map.Entry<UUID, Entry> entry : chunkEntries) {
            if (entry.getKey() != null && entry.getValue() != null) assembling.put(entry.getKey(), entry.getValue());
        }
        for (boolean got : received) if (!got) return false;
        published = Map.copyOf(assembling);
        lastPublished = now;
        assemblingSequence = -1;
        assemblingCount = 0;
        received = new boolean[0];
        assembling = new HashMap<>();
        return true;
    }

    private void resetData() {
        published = Map.of();
        assemblingSequence = -1;
        assemblingCount = 0;
        received = new boolean[0];
        assembling = new HashMap<>();
        lastPublished = 0L;
    }
}
