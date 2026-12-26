// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import java.time.Duration;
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
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The slow path of block reads from other threads (ADR-022): a read of a chunk that is not loaded
 * hops to the server thread through a queue drained a few entries per tick, so a plugin's scan of
 * unloaded terrain (a WorldEdit-style async scan) cannot starve the tick. As on Paper the caller
 * waits without a time limit (ADR-022 Amendment F); it is released only when the server will serve
 * no more reads, so a waiting reader never holds up the stop. A wait past {@link #WARN_AFTER} is
 * reported. The queue listener is installed on the first hop only.
 */
final class AsyncReads {

    /** How long a read may wait before it is reported. */
    static final Duration WARN_AFTER = Duration.ofSeconds(5);

    static final String STOPPING = "Asynchronous block read aborted: the server is stopping";

    /** Hops served per server tick. */
    static final int PER_TICK = 8;

    private static final long SLICE_MILLIS = 250;
    private static final long WARN_EVERY_NANOS = Duration.ofMinutes(1).toNanos();
    private static final long STALLED_NANOS = Duration.ofSeconds(1).toNanos();
    private static final int SERVER_FRAMES = 8;

    private final MinecraftServer server;
    private final System.Logger logger;
    private final BooleanSupplier serverEnded;
    private final long warnAfterNanos;
    private final ConcurrentLinkedQueue<Runnable> queue = new ConcurrentLinkedQueue<>();
    private final Semaphore waiting = new Semaphore(64);
    private final Set<String> warned = ConcurrentHashMap.newKeySet();
    private final AtomicLong nextSlowWarning = new AtomicLong(System.nanoTime());
    private final java.util.function.Consumer<ServerTickEvent.Post> listener = this::drain;
    private boolean installed;
    private volatile boolean closed;

    /** When the last tick seen by this class finished, to tell a stalled server from a busy one. */
    private volatile long lastTick = System.nanoTime();

    /** One per waiting caller: completes it when no server thread will serve it any more. */
    private final Set<Runnable> callers = ConcurrentHashMap.newKeySet();

    AsyncReads(MinecraftServer server, System.Logger logger) {
        this(server, logger, serverEnded(server), WARN_AFTER);
    }

    /** Whether the server thread will serve no more waiting callers. */
    static BooleanSupplier serverEnded(MinecraftServer server) {
        return () -> !server.isRunning() || server.isStopped();
    }

    /** The end of the server and the warning mark are parameters for the tests. */
    AsyncReads(
            MinecraftServer server,
            System.Logger logger,
            BooleanSupplier serverEnded,
            Duration warnAfter) {
        this.server = server;
        this.logger = logger;
        this.serverEnded = serverEnded;
        this.warnAfterNanos = warnAfter.toNanos();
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

    private synchronized void install() {
        if (!installed) {
            lastTick = System.nanoTime();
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

    /** The first caller frame that is neither Eris, the Bukkit API nor the JDK. */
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

    /** Runs {@code read} on the server thread and waits for it, as long as the server runs. */
    <T> T hop(Supplier<T> read) {
        return hopAsync(
                () -> CompletableFuture.completedFuture(read.get()),
                () -> {
                    throw new IllegalStateException(STOPPING);
                });
    }

    /**
     * Like {@link #hop} for a read that may have to wait for something else, such as a chunk load:
     * {@code read} runs on the server thread, must not block, and the caller waits for the future
     * it returns. {@code onClose} is the answer once {@link #close} was called or the server ended.
     * There is no time limit and an interrupt does not end the wait (the flag is restored), as on
     * Paper. One of the permits is held only until the server thread has served the request, so
     * slow loads do not keep other reads out of the queue.
     */
    <T> T hopAsync(Supplier<CompletableFuture<T>> read, Supplier<T> onClose) {
        long started = System.nanoTime();
        if (!await(started, millis -> waiting.tryAcquire(millis, TimeUnit.MILLISECONDS))) {
            return onClose.get();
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
                install();
            }
            if (!await(started, millis -> completes(result, millis))) {
                abandon.run();
            }
            try {
                return result.join();
            } catch (CompletionException e) {
                if (e.getCause() instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw new IllegalStateException(e.getCause());
            }
        } finally {
            callers.remove(abandon);
            release.run();
        }
    }

    /** One bounded part of a wait; true when what was waited for is there. */
    @FunctionalInterface
    private interface Slice {
        boolean await(long millis) throws InterruptedException;
    }

    /**
     * Waits in slices until {@code slice} succeeds (true) or the server will serve no more reads
     * (false). Reports a long wait.
     */
    private boolean await(long started, Slice slice) {
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    if (slice.await(SLICE_MILLIS)) {
                        return true;
                    }
                } catch (InterruptedException e) {
                    interrupted = true;
                }
                if (closed || serverEnded.getAsBoolean()) {
                    return false;
                }
                warnSlow(started);
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static boolean completes(CompletableFuture<?> future, long millis)
            throws InterruptedException {
        try {
            future.get(millis, TimeUnit.MILLISECONDS);
            return true;
        } catch (TimeoutException e) {
            return false;
        } catch (ExecutionException e) {
            return true; // the caller reads the failure
        }
    }

    /** At most one warning a minute, for all readers together. */
    private void warnSlow(long started) {
        long now = System.nanoTime();
        long next = nextSlowWarning.get();
        if (now - started < warnAfterNanos
                || now - next < 0
                || !nextSlowWarning.compareAndSet(next, now + WARN_EVERY_NANOS)) {
            return;
        }
        logger.log(
                System.Logger.Level.WARNING,
                "A block read off the server thread is still waiting after "
                        + TimeUnit.NANOSECONDS.toSeconds(now - started)
                        + " s at "
                        + callSite()
                        + " (thread "
                        + Thread.currentThread().getName()
                        + "): "
                        + reason(now)
                        + " (reported at most once a minute)");
    }

    private String reason(long now) {
        long sinceTick = now - lastTick;
        if (sinceTick < Math.min(warnAfterNanos, STALLED_NANOS)) {
            return "the server is ticking, the read is waiting for its turn or for the chunk to"
                    + " load";
        }
        StringBuilder reason =
                new StringBuilder("no tick has finished for ")
                        .append(TimeUnit.NANOSECONDS.toSeconds(sinceTick))
                        .append(" s; the server thread is at");
        StackTraceElement[] frames = server.getRunningThread().getStackTrace();
        for (int i = 0; i < Math.min(frames.length, SERVER_FRAMES); i++) {
            reason.append("\n\tat ").append(frames[i]);
        }
        return reason.toString();
    }

    private static <T> void serve(
            Supplier<CompletableFuture<T>> read, CompletableFuture<T> result, Runnable release) {
        if (result.isDone()) {
            return; // the caller was answered by close or by the end of the server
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
