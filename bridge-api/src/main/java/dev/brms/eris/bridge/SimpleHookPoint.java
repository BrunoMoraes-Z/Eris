// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Arrays;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The reference {@link HookPoint}: a copy-on-write array of handlers behind one volatile field.
 *
 * <p>{@link #hasSubscribers()} is one volatile read and allocates nothing; {@link #fire(Object)}
 * iterates the current snapshot without allocating either. Subscribing and closing copy the array
 * under a lock, which is rare (plugin enable and disable). A handler that throws is logged and
 * skipped: the failure never reaches the code that fired the hook (a mod or vanilla).
 *
 * <p>Platform call-site rule: {@code if (hook.hasSubscribers()) { build the event;
 * hook.fire(event); }}.
 *
 * @param <E> the event type
 */
public final class SimpleHookPoint<E> implements HookPoint<E> {

    private static final Consumer<?>[] NONE = new Consumer<?>[0];

    private final String name;
    private final System.Logger logger;
    private final Object lock = new Object();
    private static final BooleanSupplier[] NO_SUPPLIERS = new BooleanSupplier[0];

    // Copy-on-write snapshot: handlers[i] pairs with wants[i]; both are replaced together.
    private volatile Snapshot snapshot = Snapshot.EMPTY;

    private record Snapshot(Consumer<?>[] handlers, BooleanSupplier[] wants) {
        static final Snapshot EMPTY = new Snapshot(NONE, NO_SUPPLIERS);
    }

    /**
     * @param name the hook name, for log messages
     * @param logger where handler failures are logged
     */
    public SimpleHookPoint(String name, System.Logger logger) {
        this.name = name;
        this.logger = logger;
    }

    @Override
    public Subscription subscribe(Consumer<? super E> handler, BooleanSupplier wantsCancelled) {
        synchronized (lock) {
            Snapshot cur = snapshot;
            int n = cur.handlers().length;
            Consumer<?>[] hs = Arrays.copyOf(cur.handlers(), n + 1);
            BooleanSupplier[] ws = Arrays.copyOf(cur.wants(), n + 1);
            hs[n] = handler;
            ws[n] = wantsCancelled;
            snapshot = new Snapshot(hs, ws);
        }
        return new Subscription() {
            private boolean closed;

            @Override
            public void close() {
                synchronized (lock) {
                    if (closed) {
                        return;
                    }
                    closed = true;
                    remove(handler);
                }
            }
        };
    }

    @Override
    public boolean hasSubscribers() {
        return snapshot.handlers().length != 0;
    }

    /**
     * One volatile read of the snapshot plus one supplier call per subscriber (typically one; each
     * supplier is a map lookup and a volatile read in the Paper binding); allocates nothing. A
     * supplier that throws counts as false and is not logged here, because this runs on the hot
     * path of every mod-cancelled event.
     */
    @Override
    public boolean wantsCancelled() {
        for (BooleanSupplier wants : snapshot.wants()) {
            // a broken supplier must never reach the mod that cancelled the event
            if (wantsCancelled(wants)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Calls every handler with {@code event}, in subscription order, on the calling thread: no hop,
     * no queue, so a handler runs inside the vanilla or mod code path that fired the hook and must
     * be as cheap as that path allows. Never throws. Call sites must keep the {@link
     * #hasSubscribers()} guard: it is what makes the idle cost one volatile read and no event
     * allocation, and {@code fire} itself does not check it.
     *
     * <p>When {@code event} is {@link Vetoable} and vetoed, only the handlers whose {@code
     * wantsCancelled} supplier reads true now are called (ADR-028); plain handlers never see it.
     */
    @SuppressWarnings("unchecked")
    // The NeoForge platform finds handlers on the stack by this class and method name
    // (KickDelivery,
    // ADR-009 amendment I): renaming either changes when a kicked player is removed.
    public void fire(E event) {
        Snapshot snap = snapshot;
        // instanceof plus one interface call: no allocation on the non-vetoed fast path.
        boolean vetoed = event instanceof Vetoable v && v.vetoed();
        Consumer<?>[] handlers = snap.handlers();
        BooleanSupplier[] wants = snap.wants();
        for (int i = 0; i < handlers.length; i++) {
            if (vetoed && !wantsCancelled(wants[i])) {
                continue;
            }
            try {
                ((Consumer<E>) handlers[i]).accept(event);
            } catch (Throwable t) {
                logger.log(
                        System.Logger.Level.ERROR,
                        "A handler of hook " + name + " failed; isolated",
                        t);
            }
        }
    }

    private static boolean wantsCancelled(BooleanSupplier supplier) {
        try {
            return supplier.getAsBoolean();
        } catch (Throwable t) {
            return false;
        }
    }

    private void remove(Consumer<?> handler) {
        Snapshot cur = snapshot;
        Consumer<?>[] hs = cur.handlers();
        for (int i = 0; i < hs.length; i++) {
            if (hs[i] == handler) {
                if (hs.length == 1) {
                    snapshot = Snapshot.EMPTY;
                } else {
                    Consumer<?>[] nh = new Consumer<?>[hs.length - 1];
                    BooleanSupplier[] nw = new BooleanSupplier[hs.length - 1];
                    System.arraycopy(hs, 0, nh, 0, i);
                    System.arraycopy(hs, i + 1, nh, i, hs.length - i - 1);
                    System.arraycopy(cur.wants(), 0, nw, 0, i);
                    System.arraycopy(cur.wants(), i + 1, nw, i, hs.length - i - 1);
                    snapshot = new Snapshot(nh, nw);
                }
                return;
            }
        }
    }
}
