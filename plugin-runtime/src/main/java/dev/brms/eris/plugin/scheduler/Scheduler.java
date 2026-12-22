// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.scheduler;

import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.TickSource;
import dev.brms.eris.plugin.boundary.FailureBoundary;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Phaser;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Sync tasks run on the server thread when the {@link TickSource} fires; async tasks run on a
 * bounded pool of platform threads (no virtual threads on Java 21: {@code synchronized} pins them).
 *
 * <p>Shutdown follows Paper's {@code CraftServer#waitForAsyncTasksShutdown}: a running async task
 * is never interrupted. Paper's async pool has no limit, so there a task handed to it is already
 * running; a task scheduled after the last tick is still pending there and is cancelled when its
 * plugin is disabled. Eris's pool is bounded and its submissions do not wait for a tick, so here
 * every submitted task is run (ADR-009 Amendment C): {@link #startQueuedAsync()} grows the pool in
 * steps while tasks wait, before the plugins are disabled, and {@link #shutdown} goes on with the
 * same growth and waits for the tasks, except for {@link DetachedTask}s. A task that gets no thread
 * is counted and reported, never dropped silently.
 *
 * <p>Semantics follow Bukkit's {@code CraftScheduler}: a delay of 0 or less runs on the next tick,
 * a delay of {@code n} runs {@code n} ticks later, and a repeating task is rescheduled {@code
 * period} ticks after each run started. Every body runs through its owner's {@link
 * FailureBoundary}. When no task is due a tick takes one lock and allocates nothing.
 */
public final class Scheduler implements AutoCloseable {

    /** How long Paper waits for async tasks after the plugins are disabled: 50 polls of 100 ms. */
    public static final Duration SHUTDOWN_GRACE = Duration.ofSeconds(5);

    private static final Comparator<ScheduledTask> DUE_ORDER =
            Comparator.comparingLong(ScheduledTask::nextRun)
                    .thenComparingLong(ScheduledTask::sequence);

    /** The longest the pool grows before plugins are disabled (ADR-009 Amendment C). */
    public static final Duration GROWTH_LIMIT = Duration.ofSeconds(2);

    private static final long GROWTH_STEP_NANOS = TimeUnit.MILLISECONDS.toNanos(50);

    private final PriorityQueue<ScheduledTask> queue = new PriorityQueue<>(DUE_ORDER);
    private final Object lock = new Object();
    private final AtomicInteger ids = new AtomicInteger();
    private final ThreadPoolExecutor async;
    private final int asyncThreads;
    private final Map<Thread, FailureBoundary> running = new ConcurrentHashMap<>();
    // Async tasks submitted and not finished that the server waits for when it stops.
    private final Phaser awaited = new Phaser(1);
    private final AtomicInteger detachedRunning = new AtomicInteger();
    // Tasks skipped because their owner's boundary tripped, until the next report of that owner.
    private final Map<FailureBoundary, AtomicInteger> tripped = new ConcurrentHashMap<>();
    private volatile boolean stopping;
    // A thread was refused while stopping: go on with the threads there are.
    private boolean refusedWhileStopping;
    private final Subscription subscription;
    private final System.Logger logger;
    private final FailureBoundary server;
    // Guarded by lock.
    private boolean closed;
    private long ticksRun;
    private long sequence;

    /**
     * @param ticks the main-thread tick source
     * @param asyncThreads size of the async pool
     * @param asyncQueue how many async tasks may wait; beyond it submissions are rejected
     * @param logger log sink
     */
    public Scheduler(TickSource ticks, int asyncThreads, int asyncQueue, System.Logger logger) {
        this.logger = logger;
        this.asyncThreads = asyncThreads;
        // Eris's own tasks share one boundary that never trips: a tripped one would drop every
        // later configuration pong and hang every login (ADR-018 E.6).
        this.server =
                new FailureBoundary(
                        "Eris",
                        logger,
                        Integer.MAX_VALUE,
                        FailureBoundary.DEFAULT_WINDOW_NANOS,
                        FailureBoundary.DEFAULT_SLOW_NANOS,
                        System::nanoTime,
                        b -> {});
        AtomicInteger threadNumber = new AtomicInteger();
        ThreadFactory factory =
                runnable -> {
                    Thread thread =
                            new Thread(
                                    runnable,
                                    "Eris Async Scheduler #" + threadNumber.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                };
        this.async =
                new ThreadPoolExecutor(
                        asyncThreads,
                        asyncThreads,
                        30,
                        TimeUnit.SECONDS,
                        new ArrayBlockingQueue<>(asyncQueue),
                        factory,
                        new ThreadPoolExecutor.AbortPolicy());
        this.async.allowCoreThreadTimeOut(true);
        this.subscription = ticks.subscribe(this::tick);
    }

    /** Runs {@code body} on the next tick. Any thread. */
    public ScheduledTask runTask(FailureBoundary owner, Runnable body) {
        return add(owner, body, false, 0, 0);
    }

    /**
     * Runs {@code body} on the next tick, owned by the server and not by a plugin (disabling a
     * plugin does not cancel it), in the same order as plugin tasks: it never runs before a task
     * that was queued earlier. Any thread; never inline.
     *
     * @throws RejectedExecutionException if the scheduler is closed; nothing is queued
     */
    public ScheduledTask runServerTask(Runnable body) {
        // Checked and queued under the lock of close(): a task is either queued before the close
        // or refused, never lost silently.
        synchronized (lock) {
            if (closed) {
                throw new RejectedExecutionException("The scheduler is closed");
            }
            return add(server, body, false, 0, 0);
        }
    }

    /** Runs {@code body} after {@code delay} ticks. Any thread. */
    public ScheduledTask runTaskLater(FailureBoundary owner, long delay, Runnable body) {
        return add(owner, body, false, delay, 0);
    }

    /** Runs {@code body} after {@code delay} ticks and then every {@code period} ticks. */
    public ScheduledTask runTaskTimer(
            FailureBoundary owner, long delay, long period, Runnable body) {
        return add(owner, body, false, delay, Math.max(1, period));
    }

    /** Runs {@code body} on the async pool as soon as a thread is free. Any thread. */
    public ScheduledTask runTaskAsync(FailureBoundary owner, Runnable body) {
        ScheduledTask task = new ScheduledTask(ids.incrementAndGet(), owner, body, true, 0);
        submitAsync(task);
        return task;
    }

    /** Runs {@code body} on the async pool after {@code delay} ticks. */
    public ScheduledTask runTaskLaterAsync(FailureBoundary owner, long delay, Runnable body) {
        return add(owner, body, true, delay, 0);
    }

    /** Runs {@code body} on the async pool after {@code delay} ticks, then every {@code period}. */
    public ScheduledTask runTaskTimerAsync(
            FailureBoundary owner, long delay, long period, Runnable body) {
        return add(owner, body, true, delay, Math.max(1, period));
    }

    /** Cancels every task owned by {@code owner}. */
    public void cancelAll(FailureBoundary owner) {
        synchronized (lock) {
            queue.removeIf(task -> {
                if (task.owner() == owner) {
                    task.cancel();
                    return true;
                }
                return false;
            });
        }
    }

    /** Number of queued tick-based tasks. */
    public int pendingTasks() {
        synchronized (lock) {
            return queue.size();
        }
    }

    /**
     * The server is stopping: while submitted tasks wait for a thread the pool doubles every 50 ms,
     * never beyond one thread per unfinished task, for at most {@link #GROWTH_LIMIT}. Call before
     * the plugins are disabled, so that the tasks start while their classes can still load. Returns
     * at once, adding no thread, when nothing waits. Never throws.
     */
    public void startQueuedAsync() {
        stopping = true;
        growForStop(System.nanoTime() + GROWTH_LIMIT.toNanos());
    }

    /**
     * The same growth for the tasks of one plugin that is disabled while the server runs, or of
     * every plugin when {@code owner} is null. Does nothing once the server is stopping (the one
     * global step already ran) or when the owner's boundary tripped (its tasks do not run). Call
     * {@link #releaseAsync} afterwards, which also restores the pool's size. Never throws.
     */
    public void startQueuedAsync(FailureBoundary owner) {
        if (stopping || (owner != null && owner.tripped())) {
            return;
        }
        grow(owner, System.nanoTime() + GROWTH_LIMIT.toNanos(), true);
    }

    /**
     * Called once a plugin is disabled, before its class loader closes. Tasks of it that still have
     * no thread are withdrawn, counted and reported, so that none runs against a closed loader.
     * While the server stops they stay queued instead, for {@link #shutdown} to start.
     *
     * @return whether the class loader may be closed now; false means keep it open
     */
    public boolean releaseAsync(FailureBoundary owner) {
        if (stopping && !owner.tripped() && lastPosition(owner) > 0) {
            return false;
        }
        int unstarted = withdraw(owner);
        if (!stopping) {
            restorePoolSize();
        }
        report(owner, unstarted);
        return true;
    }

    /**
     * Stops the scheduler: queued tick-based tasks are dropped, async tasks already submitted run,
     * none is interrupted. Waits up to {@code grace} for them; returns at once when none is left.
     * Tasks that got no thread within the grace are withdrawn, counted and reported per plugin.
     *
     * @return the owners, one entry per task, of the tasks still running after the grace
     */
    public List<FailureBoundary> shutdown(Duration grace) {
        synchronized (lock) {
            if (closed) {
                return List.of();
            }
            closed = true;
            queue.clear();
        }
        stopping = true;
        subscription.close();
        long deadline = System.nanoTime() + grace.toNanos();
        // No new task from here; the pool still starts threads for the queued ones.
        async.shutdown();
        growForStop(deadline);
        // Our own registration leaving the phaser is the last arrival once no task is left.
        int phase = awaited.arriveAndDeregister();
        // As Paper's loop, an interrupt does not cut the wait short.
        boolean interrupted = Thread.interrupted();
        while (true) {
            try {
                awaited.awaitAdvanceInterruptibly(
                        phase, Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
                break;
            } catch (InterruptedException e) {
                interrupted = true;
            } catch (TimeoutException e) {
                break;
            }
        }
        reportUnstarted();
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        return List.copyOf(running.values());
    }

    /** Whether any async task, a {@link DetachedTask} included, is still running. */
    public boolean asyncTasksRunning() {
        return !running.isEmpty() || detachedRunning.get() > 0;
    }

    @Override
    public void close() {
        shutdown(SHUTDOWN_GRACE);
    }

    private ScheduledTask add(
            FailureBoundary owner, Runnable body, boolean isAsync, long delay, long period) {
        ScheduledTask task = new ScheduledTask(ids.incrementAndGet(), owner, body, isAsync, period);
        synchronized (lock) {
            task.schedule(ticksRun + Math.max(0, delay), sequence++);
            queue.add(task);
        }
        return task;
    }

    private void tick() {
        List<ScheduledTask> due = null;
        long now;
        synchronized (lock) {
            now = ++ticksRun;
            ScheduledTask head = queue.peek();
            while (head != null && head.nextRun() <= now) {
                if (due == null) {
                    due = new ArrayList<>();
                }
                due.add(queue.poll());
                head = queue.peek();
            }
        }
        if (due == null) {
            return;
        }
        for (ScheduledTask task : due) {
            if (task.isCancelled() || task.owner().blocked()) {
                continue;
            }
            if (task.isAsync()) {
                submitAsync(task);
            } else {
                task.owner().run(task.body());
            }
            if (task.period() > 0 && !task.isCancelled() && !task.owner().blocked()) {
                synchronized (lock) {
                    task.schedule(now + task.period(), sequence++);
                    queue.add(task);
                }
            }
        }
    }

    private void submitAsync(ScheduledTask task) {
        Submitted submitted = new Submitted(task, !(task.body() instanceof DetachedTask));
        if (submitted.waitedFor) {
            awaited.register();
        }
        try {
            async.execute(submitted);
        } catch (RejectedExecutionException e) {
            submitted.release();
            logger.log(
                    System.Logger.Level.WARNING,
                    "Async task " + task.id() + " of " + task.owner().plugin() + " was rejected");
        } catch (Throwable e) {
            threadRefusedOnSubmit(submitted, e);
        }
    }

    /**
     * {@code execute} wanted a new thread and the system refused it. Nothing escapes: a plugin's
     * call and the server tick go on. The threads there are take the task from the queue.
     */
    private void threadRefusedOnSubmit(Submitted submitted, Throwable cause) {
        // A thread may take the task between any two of these looks. Offering it again is then
        // harmless: whoever runs it first claims it, and the second copy does nothing.
        boolean queued =
                async.getQueue().contains(submitted)
                        || (!submitted.claimed.get()
                                && async.getPoolSize() > 0
                                && !async.isShutdown()
                                && async.getQueue().offer(submitted));
        if (!queued && !submitted.claim()) {
            queued = true;
        }
        String task =
                "async task " + submitted.task.id() + " of " + submitted.task.owner().plugin();
        if (queued) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "No new thread for " + task + "; it waits for one of the pool's",
                    cause);
        } else {
            submitted.release();
            logger.log(System.Logger.Level.ERROR, "No thread for " + task + "; not run", cause);
        }
    }

    private void growForStop(long deadline) {
        refusedWhileStopping |= !grow(null, deadline, !refusedWhileStopping);
    }

    /**
     * The one growth routine. Each step at most doubles the pool; the queue is first in, first out,
     * so for one owner the tasks ahead of its last one need threads too. After a refused thread, or
     * without {@code mayRaise}, it goes on waiting while the threads there are drain the queue.
     *
     * @return false when a thread could not be started
     */
    private boolean grow(FailureBoundary owner, long deadline, boolean mayRaise) {
        boolean interrupted = false;
        boolean raising = mayRaise;
        boolean refused = false;
        int ahead = lastPosition(owner);
        while (ahead > 0 && System.nanoTime() < deadline && (raising || async.getPoolSize() > 0)) {
            if (raising) {
                try {
                    int live = async.getPoolSize();
                    raise(Math.min(Math.max(1, live) * 2, live + ahead), deadline);
                } catch (Throwable t) {
                    raising = false;
                    refused = true;
                    keepLiveThreads();
                    logger.log(
                            System.Logger.Level.WARNING,
                            "Could not start another async thread; the queued tasks go on with "
                                    + async.getPoolSize(),
                            t);
                }
            }
            long pause = Math.min(GROWTH_STEP_NANOS, deadline - System.nanoTime());
            if (lastPosition(owner) > 0 && pause > 0) {
                interrupted |= Thread.interrupted();
                try {
                    TimeUnit.NANOSECONDS.sleep(pause);
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            ahead = lastPosition(owner);
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        return !refused;
    }

    /**
     * Starts threads up to {@code target} while tasks wait, one at a time: a single resize to the
     * target would start them all before the clock is looked at again.
     */
    private void raise(int target, long deadline) {
        int live = async.getPoolSize();
        while (live < target && !async.getQueue().isEmpty() && System.nanoTime() < deadline) {
            int next = live + 1;
            // Growing: the maximum first, the core size cannot exceed it.
            if (next > async.getMaximumPoolSize()) {
                async.setMaximumPoolSize(next);
            }
            // setCorePoolSize starts a thread only for a raise of the core size itself.
            if (next > async.getCorePoolSize()) {
                async.setCorePoolSize(next);
            } else {
                async.prestartCoreThread();
            }
            int now = async.getPoolSize();
            if (now <= live) {
                return;
            }
            live = now;
        }
    }

    private void keepLiveThreads() {
        resize(Math.max(1, async.getPoolSize()));
    }

    private void restorePoolSize() {
        if (async.getCorePoolSize() != asyncThreads || async.getMaximumPoolSize() != asyncThreads) {
            resize(asyncThreads);
        }
    }

    /**
     * Sets core and maximum size; shrinking interrupts only idle threads, never a running task.
     * Raising the core size can start a thread, which the system may refuse.
     */
    private void resize(int size) {
        try {
            if (size > async.getMaximumPoolSize()) {
                async.setMaximumPoolSize(size);
            }
            // Shrinking: the core size first, the maximum cannot go below it.
            async.setCorePoolSize(size);
        } catch (Throwable t) {
            // The size is set before the thread is started.
            logger.log(System.Logger.Level.DEBUG, "No thread while resizing the async pool", t);
        }
        async.setMaximumPoolSize(size);
    }

    /**
     * One-based position in the queue of the last task of {@code owner} that waits for a thread (of
     * any owner when null), or 0 when none waits.
     */
    private int lastPosition(FailureBoundary owner) {
        if (owner == null) {
            return async.getQueue().size();
        }
        int position = 0;
        int last = 0;
        for (Runnable waiting : async.getQueue()) {
            position++;
            Submitted submitted = (Submitted) waiting;
            if (submitted.task.owner() == owner
                    && !submitted.task.isCancelled()
                    && !submitted.claimed.get()) {
                last = position;
            }
        }
        return last;
    }

    /** Takes the queued tasks of {@code owner} out; returns how many were not cancelled. */
    private int withdraw(FailureBoundary owner) {
        int count = 0;
        for (Runnable waiting : async.getQueue()) {
            Submitted submitted = (Submitted) waiting;
            // A thread may have taken it meanwhile: then it runs and is not ours.
            if (submitted.task.owner() == owner
                    && async.getQueue().remove(submitted)
                    && submitted.claim()) {
                submitted.release();
                if (!submitted.task.isCancelled()) {
                    count++;
                }
            }
        }
        return count;
    }

    /** At the end of the stop: withdraws every queued task and reports per plugin. */
    private void reportUnstarted() {
        Map<FailureBoundary, Integer> unstarted = new LinkedHashMap<>();
        for (Runnable waiting : async.getQueue()) {
            unstarted.put(((Submitted) waiting).task.owner(), 0);
        }
        unstarted.replaceAll((owner, none) -> withdraw(owner));
        tripped.keySet().forEach(owner -> unstarted.putIfAbsent(owner, 0));
        unstarted.forEach(this::report);
    }

    /** One line for the tasks of {@code owner} that were submitted and will not run. */
    private void report(FailureBoundary owner, int unstarted) {
        AtomicInteger skipped = tripped.remove(owner);
        int failed = skipped == null ? 0 : skipped.get();
        if (owner.tripped()) {
            failed += unstarted;
            unstarted = 0;
        }
        if (unstarted + failed == 0) {
            return;
        }
        logger.log(
                System.Logger.Level.ERROR,
                (unstarted + failed)
                        + " async task(s) of plugin "
                        + owner.plugin()
                        + " did not run: "
                        + unstarted
                        + " got no thread, "
                        + failed
                        + " dropped because the plugin had failed too often");
    }

    private void run(Submitted submitted) {
        if (!submitted.claim()) {
            return;
        }
        ScheduledTask task = submitted.task;
        if (submitted.waitedFor) {
            running.put(Thread.currentThread(), task.owner());
        } else {
            detachedRunning.incrementAndGet();
        }
        try {
            if (!task.isCancelled()) {
                if (task.owner().tripped()) {
                    tripped.computeIfAbsent(task.owner(), o -> new AtomicInteger())
                            .incrementAndGet();
                } else {
                    task.owner().runAccepted(task.body());
                }
            }
        } finally {
            if (submitted.waitedFor) {
                running.remove(Thread.currentThread());
            } else {
                detachedRunning.decrementAndGet();
            }
            submitted.release();
        }
    }

    /**
     * An async task handed to the pool. The pool queues the object itself, so the queue can be
     * searched by owner. The one thread or withdrawal that claims it runs or drops it, and releases
     * it.
     */
    private final class Submitted implements Runnable {

        private final ScheduledTask task;
        private final boolean waitedFor;
        private final AtomicBoolean claimed = new AtomicBoolean();

        Submitted(ScheduledTask task, boolean waitedFor) {
            this.task = task;
            this.waitedFor = waitedFor;
        }

        @Override
        public void run() {
            Scheduler.this.run(this);
        }

        boolean claim() {
            return claimed.compareAndSet(false, true);
        }

        void release() {
            if (waitedFor) {
                awaited.arriveAndDeregister();
            }
        }
    }
}
