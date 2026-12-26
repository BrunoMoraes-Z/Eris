// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;

/**
 * The future of a chunk load, and of every stage derived from it, whose blocking waiters are never
 * left to a server thread that will run no more of the load (ADR-022 Amendment F). While the load
 * is pending, {@code join} and {@code get} on any of them wait in slices and throw once the server
 * ended. After the load completed they wait like a plain {@code CompletableFuture}, so a slow stage
 * behind it (a plugin's save) is waited for; if the stop abandoned the load they throw once the
 * stage is done. Nothing is completed from the waiting thread, and callbacks are not affected: they
 * see an abandoned load as empty.
 */
final class LoadFuture<T> extends CompletableFuture<T> {

    private static final long SLICE_NANOS = TimeUnit.MILLISECONDS.toNanos(250);

    private final BooleanSupplier serverEnded;

    /** The load this stage derives from; itself for the load. */
    private final LoadFuture<?> root;

    /** Set on the load only: the stop answered it, not the game. */
    private volatile boolean abandoned;

    /** This stage was completed by a call before the load was abandoned: its value stands. */
    private volatile boolean completedByCaller;

    LoadFuture(BooleanSupplier serverEnded) {
        this.serverEnded = serverEnded;
        this.root = this;
    }

    private LoadFuture(BooleanSupplier serverEnded, LoadFuture<?> root) {
        this.serverEnded = serverEnded;
        this.root = root;
    }

    /** Answers the load with {@code empty} because the server is stopping. */
    void abandon(T empty) {
        if (!isDone()) {
            abandoned = true;
            if (!super.complete(empty)) {
                abandoned = false;
            }
        }
    }

    @Override
    public boolean complete(T value) {
        if (!isDone() && !root.abandoned) {
            completedByCaller = true;
        }
        return super.complete(value);
    }

    @Override
    public <U> CompletableFuture<U> newIncompleteFuture() {
        return new LoadFuture<>(serverEnded, root);
    }

    @Override
    public T join() {
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    await(Long.MAX_VALUE);
                    return super.join();
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public T get() throws InterruptedException, ExecutionException {
        await(Long.MAX_VALUE);
        return super.get();
    }

    @Override
    public T get(long timeout, TimeUnit unit)
            throws InterruptedException, ExecutionException, TimeoutException {
        await(unit.toNanos(timeout));
        return super.get(0, TimeUnit.NANOSECONDS);
    }

    /**
     * Returns once done or after {@code nanos}; throws when the stop leaves nothing to wait for.
     */
    private void await(long nanos) throws InterruptedException {
        long start = System.nanoTime();
        while (!isDone()) {
            long left = nanos - (System.nanoTime() - start);
            if (left <= 0) {
                return;
            }
            try {
                super.get(Math.min(left, SLICE_NANOS), TimeUnit.NANOSECONDS);
            } catch (TimeoutException e) {
                if (!root.isDone() && serverEnded.getAsBoolean()) {
                    throw stopping();
                }
            } catch (ExecutionException | CancellationException e) {
                return; // the caller reads the failure
            }
        }
        if (root.abandoned && !completedByCaller && !isCompletedExceptionally()) {
            throw stopping();
        }
    }

    private static IllegalStateException stopping() {
        return new IllegalStateException(AsyncReads.STOPPING);
    }
}
