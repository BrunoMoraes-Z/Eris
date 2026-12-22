// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.boundary;

import dev.brms.eris.plugin.event.EventInvoker;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAccumulator;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Every call into plugin code goes through one of these, one per plugin. It catches everything the
 * plugin throws, times the call, counts calls and failures, and trips once the plugin has failed
 * {@code threshold} times inside one time window. A tripped boundary stops running event handlers,
 * tasks and commands; the trip callback disables the plugin.
 *
 * <p>The success path allocates nothing (counters are {@link LongAdder}s and the entry points take
 * the callable as a parameter instead of capturing it).
 */
public final class FailureBoundary {

    /** Default failures tolerated per window. */
    public static final int DEFAULT_THRESHOLD = 10;

    /** Default window length. */
    public static final long DEFAULT_WINDOW_NANOS = 60_000_000_000L;

    /** Default slow-call limit: one 50 ms tick. */
    public static final long DEFAULT_SLOW_NANOS = 50_000_000L;

    private final String plugin;
    private final System.Logger logger;
    private final int threshold;
    private final long windowNanos;
    private final long slowNanos;
    private final LongSupplier clock;
    private final Consumer<FailureBoundary> onTrip;

    private final LongAdder calls = new LongAdder();
    private final LongAdder failures = new LongAdder();
    private final LongAdder slowCalls = new LongAdder();
    private final LongAdder totalNanos = new LongAdder();
    private final LongAccumulator maxNanos = new LongAccumulator(Math::max, 0L);
    private final AtomicBoolean tripped = new AtomicBoolean();
    private volatile boolean retired;
    private volatile boolean disabling;
    private volatile ClassLoader contextLoader;

    private final Object windowLock = new Object();
    private long windowStart;
    private int windowFailures;

    /**
     * @param plugin the plugin name, for log messages
     * @param logger where failures are logged
     * @param threshold failures per window that trip the boundary
     * @param windowNanos the window length
     * @param slowNanos calls slower than this are counted as slow
     * @param clock a monotonic nanosecond clock
     * @param onTrip called once when the boundary trips, on the failing thread
     */
    public FailureBoundary(
            String plugin,
            System.Logger logger,
            int threshold,
            long windowNanos,
            long slowNanos,
            LongSupplier clock,
            Consumer<FailureBoundary> onTrip) {
        this.plugin = plugin;
        this.logger = logger;
        this.threshold = threshold;
        this.windowNanos = windowNanos;
        this.slowNanos = slowNanos;
        this.clock = clock;
        this.onTrip = onTrip;
        this.windowStart = clock.getAsLong();
    }

    /** A boundary with the default limits and the system clock. */
    public static FailureBoundary withDefaults(
            String plugin, System.Logger logger, Consumer<FailureBoundary> onTrip) {
        return new FailureBoundary(
                plugin,
                logger,
                DEFAULT_THRESHOLD,
                DEFAULT_WINDOW_NANOS,
                DEFAULT_SLOW_NANOS,
                System::nanoTime,
                onTrip);
    }

    /**
     * Sets the thread context class loader installed around every call into the plugin (ADR-007:
     * the plugin layer, so that {@code ServiceLoader} and friends inside plugin libraries find
     * plugin-layer classes instead of the game layer's). {@code null} leaves it untouched. The
     * previous loader is restored when the call returns, normally or not.
     */
    public void contextLoader(ClassLoader loader) {
        this.contextLoader = loader;
    }

    /** The plugin this boundary guards. */
    public String plugin() {
        return plugin;
    }

    /** Whether the boundary has tripped or been retired, so its plugin must not run any more. */
    public boolean blocked() {
        return tripped.get() || retired;
    }

    /**
     * Whether the boundary has tripped. A tripped boundary skips {@code invoke} and {@code run}.
     */
    public boolean tripped() {
        return tripped.get();
    }

    /** Calls an event handler. Returns false when it threw or the boundary has tripped. */
    public boolean invoke(EventInvoker invoker, Object event) {
        if (tripped.get() || retired) {
            return false;
        }
        long start = clock.getAsLong();
        Thread thread = Thread.currentThread();
        ClassLoader context = contextLoader;
        ClassLoader previous = context == null ? null : enter(thread, context);
        try {
            invoker.invoke(event);
        } catch (Throwable t) {
            failed(start, "event " + event.getClass().getName(), t);
            return false;
        } finally {
            if (context != null) {
                thread.setContextClassLoader(previous);
            }
        }
        succeeded(start);
        return true;
    }

    /** Runs a task or callback. Returns false when it threw or the boundary has tripped. */
    public boolean run(Runnable task) {
        if (tripped.get() || retired) {
            return false;
        }
        long start = clock.getAsLong();
        Thread thread = Thread.currentThread();
        ClassLoader context = contextLoader;
        ClassLoader previous = context == null ? null : enter(thread, context);
        try {
            task.run();
        } catch (Throwable t) {
            failed(start, "task", t);
            return false;
        } finally {
            if (context != null) {
                thread.setContextClassLoader(previous);
            }
        }
        succeeded(start);
        return true;
    }

    /**
     * Runs a task that was accepted while the plugin was enabled and has been waiting for a thread
     * since: {@link #retire()} does not drop it (on Paper it would already be running), a trip
     * does.
     */
    public boolean runAccepted(Runnable task) {
        return !tripped.get() && lifecycle("task", task::run);
    }

    /**
     * Runs a plugin-facing step that may throw a checked exception (for example a command), unless
     * the boundary has tripped or been retired. Returns false when it threw or was skipped.
     */
    public boolean guarded(String what, ThrowingRunnable step) {
        if (tripped.get() || retired) {
            return false;
        }
        return lifecycle(what, step);
    }

    /**
     * Runs a lifecycle step ({@code onLoad}, {@code onEnable}, {@code onDisable}, a command). It
     * runs even when the boundary has tripped, because a tripped plugin still has to be disabled.
     * Returns false when the step threw.
     */
    public boolean lifecycle(String what, ThrowingRunnable step) {
        long start = clock.getAsLong();
        Thread thread = Thread.currentThread();
        ClassLoader context = contextLoader;
        ClassLoader previous = context == null ? null : enter(thread, context);
        try {
            step.run();
        } catch (Throwable t) {
            failed(start, what, t);
            return false;
        } finally {
            if (context != null) {
                thread.setContextClassLoader(previous);
            }
        }
        succeeded(start);
        return true;
    }

    /**
     * The plugin is being disabled: from here its failures are logged and counted but never trip
     * the boundary. A task still running then fails on calls a disabled plugin may not make, as on
     * Paper, and a trip would drop the plugin's other tasks, which still have to save.
     */
    public void disabling() {
        disabling = true;
    }

    /** Stops all further handler and task calls; used when the plugin is disabled. */
    public void retire() {
        retired = true;
    }

    /** Current counters. */
    public BoundaryStats stats() {
        return new BoundaryStats(
                calls.sum(),
                failures.sum(),
                slowCalls.sum(),
                totalNanos.sum(),
                maxNanos.get(),
                tripped.get());
    }

    private static ClassLoader enter(Thread thread, ClassLoader context) {
        ClassLoader previous = thread.getContextClassLoader();
        thread.setContextClassLoader(context);
        return previous;
    }

    private void succeeded(long start) {
        record(clock.getAsLong() - start);
    }

    private void record(long elapsed) {
        calls.increment();
        totalNanos.add(elapsed);
        maxNanos.accumulate(elapsed);
        if (elapsed > slowNanos) {
            slowCalls.increment();
        }
    }

    private void failed(long start, String what, Throwable t) {
        record(clock.getAsLong() - start);
        failures.increment();
        logger.log(
                System.Logger.Level.ERROR,
                "Plugin " + plugin + " threw while handling " + what + "; isolated",
                t);
        boolean trip = false;
        synchronized (windowLock) {
            long now = clock.getAsLong();
            if (now - windowStart > windowNanos) {
                windowStart = now;
                windowFailures = 0;
            }
            windowFailures++;
            if (windowFailures >= threshold && !disabling && tripped.compareAndSet(false, true)) {
                trip = true;
            }
        }
        if (trip) {
            logger.log(
                    System.Logger.Level.ERROR,
                    "Plugin "
                            + plugin
                            + " failed "
                            + threshold
                            + " times within its failure window and will be disabled");
            try {
                onTrip.accept(this);
            } catch (RuntimeException e) {
                logger.log(System.Logger.Level.ERROR, "Disabling " + plugin + " failed", e);
            }
        }
    }
}
