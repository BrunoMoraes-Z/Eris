// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerInfo;
import net.minecraft.server.ServerInterface;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The slow path of block reads from other threads (ADR-022): a read of a chunk that is not loaded
 * hops to the server thread through a queue drained a few entries per tick, so a plugin's scan of
 * unloaded terrain (a WorldEdit-style async scan) cannot starve the tick, and never waits without a
 * bound. One bound covers every step of a call (Amendment F, {@link ReadLimits}); a caller that
 * reaches it gets an {@code IllegalStateException} with the message {@link #TIMED_OUT}. A stall of
 * the server thread is paid for once: after a read gave up on it, later reads give up at once until
 * the end of the next tick. The queue listener is installed on the first hop only.
 */
final class AsyncReads {

    static final String TIMED_OUT = "Asynchronous block read timed out";

    /** Hops served per server tick. */
    static final int PER_TICK = 8;

    private static final long WARN_PERIOD_NANOS = TimeUnit.MINUTES.toNanos(1);

    /** {@link #lastSlowWarning} before the first one; {@code nanoTime} may be negative. */
    private static final long NEVER = Long.MIN_VALUE;

    private final MinecraftServer server;
    private final System.Logger logger;
    private final ReadLimits limits;
    private final ConcurrentLinkedQueue<Runnable> queue = new ConcurrentLinkedQueue<>();
    private final Semaphore waiting = new Semaphore(64);
    private final Set<String> warned = ConcurrentHashMap.newKeySet();
    private final java.util.function.Consumer<ServerTickEvent.Post> listener = this::drain;
    private final AtomicLong lastSlowWarning = new AtomicLong(NEVER);
    private boolean installed;
    private boolean closed;

    /** When the server thread last finished a tick, or when the listener was installed. */
    private volatile long lastTick;

    /**
     * The {@link #lastTick} of a server thread that stood still when a read gave up on it. The
     * stall is over once {@code lastTick} moves on, so a tick that ends while the reader gives up
     * leaves nothing behind.
     */
    private volatile long stalledTick = NEVER;

    /** One per waiting caller: completes it when no server thread will serve it any more. */
    private final Set<Runnable> callers = ConcurrentHashMap.newKeySet();

    AsyncReads(MinecraftServer server, System.Logger logger) {
        this(server, logger, limitsOf(server));
    }

    /**
     * The limits of a server: only a dedicated server has the watchdog's {@code max-tick-time},
     * which {@code DedicatedServer#getMaxTickLength} reads from the same property.
     */
    static ReadLimits limitsOf(ServerInfo server) {
        return ReadLimits.of(
                server instanceof ServerInterface dedicated
                        ? dedicated.getProperties().maxTickTime
                        : 0);
    }

    AsyncReads(MinecraftServer server, System.Logger logger, ReadLimits limits) {
        this.server = server;
        this.logger = logger;
        this.limits = limits;
    }

    /**
     * Stops serving: every waiting caller, and every later one, gets the answer it asked for in
     * this case at once, instead of waiting for a server thread that is stopping.
     */
    synchronized void close() {
        closed = true;
        if (installed) {
            NeoForge.EVENT_BUS.unregister(listener);
            installed = false;
        }
        queue.clear();
        callers.forEach(Runnable::run);
        callers.clear();
    }

    private synchronized void install(long now) {
        if (!installed) {
            lastTick = now;
            NeoForge.EVENT_BUS.addListener(listener);
            installed = true;
        }
    }

    private void drain(ServerTickEvent.Post event) {
        lastTick = System.nanoTime();
        for (int i = 0; i < PER_TICK; i++) {
            Runnable task = queue.poll();
            if (task == null) {
                return;
            }
            task.run();
        }
    }

    /** One warning per plugin call site that reads blocks off the server thread. */
    void warnOnce(String operation) {
        warnOnce(
                "reads blocks off the server thread (" + operation + ")",
                "it works, but a read of an unloaded chunk waits for the server thread");
    }

    /** The same for a chunk snapshot, which always waits for the server thread. */
    void warnSnapshotOnce() {
        warnOnce(
                "takes a chunk snapshot off the server thread",
                "it works, but every such call waits for the server thread to make the copy");
    }

    private void warnOnce(String what, String consequence) {
        String site = callSite();
        if (warned.add(site)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "A plugin "
                            + what
                            + " at "
                            + site
                            + ": "
                            + consequence
                            + " (once per call site)");
        }
    }

    /** The first frame of this thread that belongs neither to Eris, Bukkit nor the JDK. */
    private static String callSite() {
        return StackWalker.getInstance()
                .walk(frames ->
                        frames.filter(f ->
                                        !f.getClassName().startsWith("dev.brms.eris.")
                                                && !f.getClassName().startsWith("java.")
                                                && !f.getClassName().startsWith("org.bukkit.")
                                                && !f.getClassName().startsWith("jdk."))
                                .findFirst()
                                .map(f ->
                                        f.getClassName()
                                                + "#"
                                                + f.getMethodName()
                                                + ":"
                                                + f.getLineNumber())
                                .orElse("unknown"));
    }

    /**
     * Runs {@code read} on the server thread and waits at most the bound of {@link ReadLimits}
     * (ADR-022 Amendment F).
     */
    <T> T hop(Supplier<T> read) {
        return hopAsync(
                () -> CompletableFuture.completedFuture(read.get()),
                () -> {
                    throw new IllegalStateException(
                            "Asynchronous block read aborted: the server is stopping");
                });
    }

    /**
     * Like {@link #hop} for a read that may have to wait for something else, such as a chunk load:
     * {@code read} runs on the server thread, must not block, and the caller waits for the future
     * it returns. One bound, taken on entry, covers the permit, the queue and whatever the future
     * waits for (ADR-022 Amendment F). {@code onClose} is the answer once {@link #close} was
     * called. One of the permits is held only until the server thread has served the request, so
     * slow loads do not keep other reads out of the queue.
     */
    <T> T hopAsync(Supplier<CompletableFuture<T>> read, Supplier<T> onClose) {
        long start = System.nanoTime();
        synchronized (this) {
            if (closed) {
                return onClose.get();
            }
            if (stalled()) {
                throw new IllegalStateException(TIMED_OUT);
            }
            install(start);
        }
        try {
            within(
                    start,
                    nanos -> {
                        if (!waiting.tryAcquire(nanos, TimeUnit.NANOSECONDS)) {
                            throw new TimeoutException();
                        }
                        return null;
                    });
        } catch (TimeoutException e) {
            throw giveUp(null);
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Asynchronous block read interrupted", e);
        }
        AtomicBoolean permit = new AtomicBoolean(true);
        Runnable release =
                () -> {
                    if (permit.getAndSet(false)) {
                        waiting.release();
                    }
                };
        CompletableFuture<T> result = new CompletableFuture<>();
        Runnable abandon =
                () -> {
                    try {
                        result.complete(onClose.get());
                    } catch (Throwable t) {
                        result.completeExceptionally(t);
                    }
                };
        try {
            synchronized (this) {
                if (closed) {
                    return onClose.get();
                }
                callers.add(abandon);
                queue.add(() -> serve(read, result, release));
            }
            try {
                return within(start, nanos -> result.get(nanos, TimeUnit.NANOSECONDS));
            } catch (TimeoutException e) {
                throw giveUp(result);
            } catch (ExecutionException e) {
                if (e.getCause() instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw new IllegalStateException(e.getCause());
            } catch (InterruptedException e) {
                result.cancel(false);
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Asynchronous block read interrupted", e);
            }
        } finally {
            callers.remove(abandon);
            release.run();
        }
    }

    /** One of the waits of a call, for at most the given time. */
    private interface Step<T> {
        T await(long nanos) throws InterruptedException, ExecutionException, TimeoutException;
    }

    /**
     * Waits for one step of the call that began at {@code start}, no longer than the call's bound,
     * and warns when the call passes the warning mark during it.
     */
    private <T> T within(long start, Step<T> step)
            throws InterruptedException, ExecutionException, TimeoutException {
        long untilWarning = start + limits.warnNanos() - System.nanoTime();
        if (untilWarning > 0) {
            try {
                return step.await(untilWarning);
            } catch (TimeoutException e) {
                warnSlow();
            }
        }
        return step.await(Math.max(0, start + limits.boundNanos() - System.nanoTime()));
    }

    /** At most one warning a minute for the whole server: one stall can hold many readers. */
    private void warnSlow() {
        if (limits.boundNanos() <= limits.warnNanos()) {
            return; // the exception comes at the same moment
        }
        long now = System.nanoTime();
        long last = lastSlowWarning.get();
        if ((last != NEVER && now - last < WARN_PERIOD_NANOS)
                || !lastSlowWarning.compareAndSet(last, now)) {
            return;
        }
        long sinceTick = now - lastTick;
        String reason =
                sinceTick >= limits.warnNanos()
                        ? "the server thread has not finished a tick for "
                                + TimeUnit.NANOSECONDS.toSeconds(sinceTick)
                                + " s"
                        : "the server is ticking, so it waits for its turn or for the chunk to load";
        logger.log(
                System.Logger.Level.WARNING,
                "A plugin's block read off the server thread at "
                        + callSite()
                        + " (thread "
                        + Thread.currentThread().getName()
                        + ") has waited "
                        + TimeUnit.NANOSECONDS.toSeconds(limits.warnNanos())
                        + " s and gives up after "
                        + TimeUnit.NANOSECONDS.toSeconds(limits.boundNanos())
                        + " s: "
                        + reason
                        + " (at most one such line per minute)");
    }

    /**
     * Ends a call that reached its bound. If the server thread stands still, the reads that start
     * before the end of its next tick do not wait for it as well.
     */
    private IllegalStateException giveUp(CompletableFuture<?> result) {
        noteGiveUp(lastTick, System.nanoTime());
        if (result != null) {
            result.cancel(false);
        }
        return new IllegalStateException(TIMED_OUT);
    }

    /** What a reader that gave up at {@code now} learnt, having seen {@code seenTick}. */
    void noteGiveUp(long seenTick, long now) {
        if (now - seenTick >= limits.warnNanos()) {
            stalledTick = seenTick;
        }
    }

    /** Whether reads give up at once: a read gave up during a stall that no tick has ended. */
    boolean stalled() {
        long seen = stalledTick;
        return seen != NEVER && seen == lastTick;
    }

    long lastTick() {
        return lastTick;
    }

    private static <T> void serve(
            Supplier<CompletableFuture<T>> read, CompletableFuture<T> result, Runnable release) {
        if (result.isDone()) {
            return; // the caller gave up, or was answered by close
        }
        try {
            read.get()
                    .whenComplete((value, failure) -> {
                        if (failure == null) {
                            result.complete(value);
                        } else {
                            result.completeExceptionally(
                                    failure instanceof CompletionException
                                                    && failure.getCause() != null
                                            ? failure.getCause()
                                            : failure);
                        }
                    });
        } catch (Throwable t) {
            result.completeExceptionally(t);
        } finally {
            release.run();
        }
    }
}
