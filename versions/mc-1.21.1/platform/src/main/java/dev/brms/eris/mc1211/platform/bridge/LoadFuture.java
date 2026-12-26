// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/**
 * The future of a chunk load, and of every stage derived from it, whose blocking waiters are never
 * left to a server thread that will run no more of the load (ADR-022 Amendment F). {@code join} and
 * {@code get} wait in slices and throw once the server ended, or when the stop abandoned the load.
 * Nothing is completed from the waiting thread, and callbacks are not affected: they see an
 * abandoned load as empty.
 */
final class LoadFuture<T> extends CompletableFuture<T> {

    private static final long SLICE_NANOS = TimeUnit.MILLISECONDS.toNanos(250);

    private final BooleanSupplier serverEnded;

    /** Shared with the derived stages: the stop answered this load, not the game. */
    private final AtomicBoolean abandoned;

    LoadFuture(BooleanSupplier serverEnded) {
        this(serverEnded, new AtomicBoolean());
    }

    private LoadFuture(BooleanSupplier serverEnded, AtomicBoolean abandoned) {
        this.serverEnded = serverEnded;
        this.abandoned = abandoned;
    }

    /** Answers {@code empty} because the server is stopping. */
    void abandon(T empty) {
        if (!isDone()) {
            abandoned.set(true);
            complete(empty);
        }
    }

    @Override
    public <U> CompletableFuture<U> newIncompleteFuture() {
        return new LoadFuture<>(serverEnded, abandoned);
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

    /** Returns once done or after {@code nanos}; throws when there is nothing left to wait for. */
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
                if (serverEnded.getAsBoolean()) {
                    throw stopping();
                }
            } catch (ExecutionException | CancellationException e) {
                return; // the caller reads the failure
            }
        }
        if (abandoned.get()) {
            throw stopping();
        }
    }

    private static IllegalStateException stopping() {
        return new IllegalStateException(AsyncReads.STOPPING);
    }
}
