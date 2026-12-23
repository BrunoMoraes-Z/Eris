// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The slow path of block reads from other threads (ADR-022): a read of a chunk that is not loaded
 * hops to the server thread through a queue drained a few entries per tick, so a plugin's scan of
 * unloaded terrain (a WorldEdit-style async scan) cannot starve the tick, and never waits without a
 * bound. A caller that waits longer than {@link #TIMEOUT_SECONDS} gets {@code
 * IllegalStateException("Asynchronous block read timed out")}. The queue listener is installed on
 * the first hop only.
 */
final class AsyncReads {

    static final long TIMEOUT_SECONDS = 5;

    /** Hops served per server tick. */
    static final int PER_TICK = 8;

    private final MinecraftServer server;
    private final System.Logger logger;
    private final ConcurrentLinkedQueue<Runnable> queue = new ConcurrentLinkedQueue<>();
    private final Semaphore waiting = new Semaphore(64);
    private final Set<String> warned = ConcurrentHashMap.newKeySet();
    private final java.util.function.Consumer<ServerTickEvent.Post> listener = this::drain;
    private boolean installed;
    private boolean closed;

    /** One per waiting caller: completes it when no server thread will serve it any more. */
    private final Set<Runnable> callers = ConcurrentHashMap.newKeySet();

    AsyncReads(MinecraftServer server, System.Logger logger) {
        this.server = server;
        this.logger = logger;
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
            NeoForge.EVENT_BUS.addListener(listener);
            installed = true;
        }
    }

    private void drain(ServerTickEvent.Post event) {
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
        String site =
                StackWalker.getInstance()
                        .walk(frames ->
                                frames.filter(f ->
                                                !f.getClassName().startsWith("dev.brms.eris.")
                                                        && !f.getClassName().startsWith("java.")
                                                        && !f.getClassName()
                                                                .startsWith("org.bukkit.")
                                                        && !f.getClassName().startsWith("jdk."))
                                        .findFirst()
                                        .map(f ->
                                                f.getClassName()
                                                        + "#"
                                                        + f.getMethodName()
                                                        + ":"
                                                        + f.getLineNumber())
                                        .orElse("unknown"));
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

    /** Runs {@code read} on the server thread and waits at most the timeout. */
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
     * it returns, with one bound over both steps. {@code onClose} is the answer once {@link #close}
     * was called. One of the permits is held only until the server thread has served the request,
     * so slow loads do not keep other reads out of the queue.
     */
    <T> T hopAsync(Supplier<CompletableFuture<T>> read, Supplier<T> onClose) {
        try {
            if (!waiting.tryAcquire(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Asynchronous block read timed out");
            }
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
                install();
            }
            try {
                return result.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                result.cancel(false);
                throw new IllegalStateException("Asynchronous block read timed out");
            } catch (java.util.concurrent.ExecutionException e) {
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
