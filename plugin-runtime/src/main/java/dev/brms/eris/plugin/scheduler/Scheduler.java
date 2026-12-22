// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.scheduler;

import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.TickSource;
import dev.brms.eris.plugin.boundary.FailureBoundary;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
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
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Sync tasks run on the server thread when the {@link TickSource} fires; async tasks run on a
 * bounded pool of platform threads (no virtual threads on Java 21: {@code synchronized} pins them).
 *
 * <p>Shutdown follows Paper's {@code CraftServer#waitForAsyncTasksShutdown}: an async task is never
 * interrupted, and one that was submitted always gets to run. Paper's async pool has no limit, so
 * there a submitted task is already running; {@link #startQueuedAsync()} gives every task still
 * waiting here its thread, and {@link #shutdown} waits for them, except for {@link DetachedTask}s.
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

    private final PriorityQueue<ScheduledTask> queue = new PriorityQueue<>(DUE_ORDER);
    private final Object lock = new Object();
    private final AtomicInteger ids = new AtomicInteger();
    private final ThreadPoolExecutor async;
    private final Map<Thread, FailureBoundary> running = new ConcurrentHashMap<>();
    // Async tasks submitted and not finished that the server waits for when it stops.
    private final Phaser awaited = new Phaser(1);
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
     * Gives every async task that is waiting for a thread its own, beyond the pool's size. Call
     * when the server stops, before the plugins are disabled, so that their tasks run while their
     * classes can still load.
     */
    public void startQueuedAsync() {
        int wanted = async.getActiveCount() + async.getQueue().size();
        if (wanted > async.getCorePoolSize()) {
            async.setMaximumPoolSize(wanted);
            async.setCorePoolSize(wanted);
        }
    }

    /**
     * Stops the scheduler: queued tick-based tasks are dropped, async tasks already submitted run,
     * none is interrupted. Waits up to {@code grace} for them; returns at once when none is left.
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
        subscription.close();
        startQueuedAsync();
        async.shutdown();
        try {
            // Our own registration leaving the phaser is the last arrival once no task is left.
            awaited.awaitAdvanceInterruptibly(
                    awaited.arriveAndDeregister(), grace.toNanos(), TimeUnit.NANOSECONDS);
            return List.of();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (TimeoutException e) {
            // Reported below.
        }
        return List.copyOf(running.values());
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
        boolean waitedFor = !(task.body() instanceof DetachedTask);
        if (waitedFor) {
            awaited.register();
        }
        try {
            async.execute(() -> run(task, waitedFor));
        } catch (RejectedExecutionException e) {
            if (waitedFor) {
                awaited.arriveAndDeregister();
            }
            logger.log(
                    System.Logger.Level.WARNING,
                    "Async task " + task.id() + " of " + task.owner().plugin() + " was rejected");
        }
    }

    private void run(ScheduledTask task, boolean waitedFor) {
        if (waitedFor) {
            running.put(Thread.currentThread(), task.owner());
        }
        try {
            if (!task.isCancelled()) {
                task.owner().runAccepted(task.body());
            }
        } finally {
            if (waitedFor) {
                running.remove(Thread.currentThread());
                awaited.arriveAndDeregister();
            }
        }
    }
}
