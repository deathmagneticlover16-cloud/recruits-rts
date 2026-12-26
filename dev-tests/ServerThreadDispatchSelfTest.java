import ee.lastpagans.recruitsrtscamera.regiment.MoraleShockService;
import ee.lastpagans.recruitsrtscamera.runtime.OwnerThreadDispatcher;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Regression tests for owner-thread dispatch and morale shock execution.
 *
 * <p>Earlier, BattleMechanicsManager.applyShock dispatched a lambda that called applyShock
 * again. On the server thread the dispatcher runs work inline, so every call recursed until
 * StackOverflowError. These tests pin the fixed contract: dispatch and execution are separate,
 * and every shock is processed exactly once whether submitted on the server (owner) thread or
 * on a worker thread.</p>
 */
public final class ServerThreadDispatchSelfTest {
    private static int checks;

    public static void main(String[] args) throws Exception {
        serverThreadShockRunsInlineOnce();
        workerThreadShockQueuesThenRunsOnceOnOwner();
        concurrentWorkersEachProcessedOnce();
        duplicateKeysDedupedAcrossThreads();
        nestedDispatchFromDrainedWorkRunsOnce();
        accidentalSelfDispatchIsBoundedNotFatal();
        laterAlwaysQueues();
        invalidShocksAreIgnored();
        drainBudgetAndErrorsDoNotLoseOrRepeatWork();
        System.out.println("ServerThreadDispatchSelfTest passed " + checks + " checks.");
    }

    /** A fake server: one owner thread, a dispatcher, the shock service, and a recording world. */
    private static final class Rig implements MoraleShockService.Environment {
        final Thread owner = Thread.currentThread();
        final List<String> reports = new ArrayList<>();
        final OwnerThreadDispatcher dispatcher = new OwnerThreadDispatcher(reports::add);
        final MoraleShockService shocks = new MoraleShockService(
                work -> dispatcher.dispatch(Thread.currentThread() == owner, work));
        final AtomicInteger applied = new AtomicInteger();
        final AtomicInteger offOwnerWrites = new AtomicInteger();
        volatile double totalDelta;
        long now = 1000L;
        double resolve = 35.0D;

        @Override public long now() { return now; }
        @Override public synchronized double applyShock(UUID groupId, double raw) {
            if (Thread.currentThread() != owner) offOwnerWrites.incrementAndGet();
            applied.incrementAndGet();
            double delta = ee.lastpagans.recruitsrtscamera.regiment.MoraleMath.resolvedShock(raw, resolve);
            totalDelta += delta;
            return delta;
        }

        int drain() { return dispatcher.drain(Integer.MAX_VALUE, e -> { throw e; }); }
    }

    private static void serverThreadShockRunsInlineOnce() {
        Rig rig = new Rig();
        UUID group = UUID.randomUUID();
        // Before the fix this call overflowed the stack.
        rig.shocks.submit(rig, group, "officer:a", 10.0D);
        check(rig.applied.get() == 1, "server-thread shock applies immediately, once");
        check(rig.dispatcher.pending() == 0, "server-thread shock is not also queued");
        check(rig.drain() == 0 && rig.applied.get() == 1, "draining afterwards does not apply it again");
        check(rig.totalDelta < 0.0D, "shock lowers morale");
        check(rig.reports.isEmpty(), "no recursion report for a normal shock");
    }

    private static void workerThreadShockQueuesThenRunsOnceOnOwner() throws Exception {
        Rig rig = new Rig();
        UUID group = UUID.randomUUID();
        Thread worker = new Thread(() -> rig.shocks.submit(rig, group, "standard:b", 10.0D), "rts-worker");
        worker.start();
        worker.join();
        check(rig.applied.get() == 0, "worker-thread shock is not executed on the worker");
        check(rig.dispatcher.pending() == 1, "worker-thread shock is queued exactly once");
        check(rig.drain() == 1, "drain runs the queued shock");
        check(rig.applied.get() == 1, "worker-thread shock applies once after the drain");
        check(rig.offOwnerWrites.get() == 0, "morale is written on the owner thread");
        check(rig.drain() == 0 && rig.applied.get() == 1, "a second drain applies nothing");
    }

    private static void concurrentWorkersEachProcessedOnce() throws Exception {
        Rig rig = new Rig();
        UUID group = UUID.randomUUID();
        int threads = 8, perThread = 250;
        CountDownLatch start = new CountDownLatch(1);
        List<Thread> workers = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            int id = t;
            Thread worker = new Thread(() -> {
                try { start.await(); } catch (InterruptedException ignored) { return; }
                for (int i = 0; i < perThread; i++) rig.shocks.submit(rig, group, "w" + id + ":" + i, 0.01D);
            });
            workers.add(worker);
            worker.start();
        }
        start.countDown();
        for (Thread worker : workers) worker.join();
        int total = threads * perThread;
        check(rig.dispatcher.pending() == total, "every concurrent submission is queued once");
        check(rig.drain() == total, "every queued submission runs");
        check(rig.applied.get() == total, "each distinct shock is processed exactly once");
        check(rig.offOwnerWrites.get() == 0, "no concurrent submission writes off the owner thread");
    }

    private static void duplicateKeysDedupedAcrossThreads() throws Exception {
        Rig rig = new Rig();
        UUID group = UUID.randomUUID();
        rig.shocks.submit(rig, group, "general:c", 12.0D);
        Thread worker = new Thread(() -> rig.shocks.submit(rig, group, "general:c", 12.0D));
        worker.start();
        worker.join();
        rig.drain();
        check(rig.applied.get() == 1, "the same event reported from two threads counts once");
        rig.now += ee.lastpagans.recruitsrtscamera.regiment.MoraleMath.ShockLedger.DEDUPE_TICKS + 1L; // outside the dedupe window
        rig.shocks.submit(rig, group, "general:c", 12.0D);
        check(rig.applied.get() == 2, "the same key after the window is a new event");
        rig.shocks.submit(rig, group, null, 2.0D);
        rig.shocks.submit(rig, group, null, 2.0D);
        check(rig.applied.get() == 4, "unkeyed shocks are never deduplicated");
    }

    /** handleDeath runs from a drain and itself calls applyShock: nested, not recursive. */
    private static void nestedDispatchFromDrainedWorkRunsOnce() throws Exception {
        Rig rig = new Rig();
        UUID group = UUID.randomUUID();
        Thread worker = new Thread(() -> rig.dispatcher.dispatch(false,
                () -> rig.shocks.submit(rig, group, "officer:d", 22.0D)));
        worker.start();
        worker.join();
        check(rig.drain() == 1, "the deferred death handler runs once");
        check(rig.applied.get() == 1, "its shock runs inline inside the drain, once");
        check(rig.dispatcher.pending() == 0, "nothing is left queued");
    }

    /** The original bug shape. It must now degrade to a logged report, never a crash. */
    private static void accidentalSelfDispatchIsBoundedNotFatal() {
        Rig rig = new Rig();
        AtomicInteger calls = new AtomicInteger();
        Runnable[] buggy = new Runnable[1];
        buggy[0] = () -> {
            calls.incrementAndGet();
            rig.dispatcher.dispatch(true, buggy[0]);
        };
        boolean overflow = false;
        try {
            rig.dispatcher.dispatch(true, buggy[0]);
        } catch (StackOverflowError error) {
            overflow = true;
        }
        check(!overflow, "self-dispatch no longer overflows the stack");
        check(calls.get() == OwnerThreadDispatcher.MAX_INLINE_DEPTH, "inline nesting stops at the depth guard");
        check(rig.reports.size() == 1, "self-dispatch is reported once");
        check(rig.dispatcher.pending() == 1, "the overflowing step is queued instead of run");
        rig.dispatcher.clear();
    }

    private static void laterAlwaysQueues() {
        Rig rig = new Rig();
        AtomicInteger runs = new AtomicInteger();
        rig.dispatcher.later(runs::incrementAndGet);
        check(runs.get() == 0 && rig.dispatcher.pending() == 1, "later queues even on the owner thread");
        rig.drain();
        check(runs.get() == 1, "later work runs once at the drain");
    }

    private static void invalidShocksAreIgnored() {
        Rig rig = new Rig();
        UUID group = UUID.randomUUID();
        rig.shocks.submit(rig, group, "x", 0.0D);
        rig.shocks.submit(rig, group, "y", -3.0D);
        rig.shocks.submit(rig, group, "z", Double.NaN);
        rig.shocks.submit(rig, null, "n", 5.0D);
        rig.shocks.submit(null, group, "e", 5.0D);
        check(rig.applied.get() == 0 && rig.dispatcher.pending() == 0, "invalid shocks are neither run nor queued");
    }

    private static void drainBudgetAndErrorsDoNotLoseOrRepeatWork() {
        OwnerThreadDispatcher dispatcher = new OwnerThreadDispatcher(null);
        AtomicInteger runs = new AtomicInteger();
        List<RuntimeException> errors = new ArrayList<>();
        dispatcher.dispatch(false, () -> { throw new IllegalStateException("boom"); });
        for (int i = 0; i < 5; i++) dispatcher.dispatch(false, runs::incrementAndGet);
        check(dispatcher.drain(3, errors::add) == 3, "drain honours its budget");
        check(errors.size() == 1 && runs.get() == 2, "a failing task is reported and does not stop the drain");
        check(dispatcher.drain(100, errors::add) == 3 && runs.get() == 5, "the rest runs at the next drain, once each");
        check(dispatcher.drain(100, errors::add) == 0 && errors.size() == 1, "failed work is not retried");
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
