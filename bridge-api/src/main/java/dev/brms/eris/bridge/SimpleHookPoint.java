// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Arrays;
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
    private volatile Consumer<?>[] handlers = NONE;

    /**
     * @param name the hook name, for log messages
     * @param logger where handler failures are logged
     */
    public SimpleHookPoint(String name, System.Logger logger) {
        this.name = name;
        this.logger = logger;
    }

    @Override
    public Subscription subscribe(Consumer<? super E> handler) {
        synchronized (lock) {
            Consumer<?>[] next = Arrays.copyOf(handlers, handlers.length + 1);
            next[next.length - 1] = handler;
            handlers = next;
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
        return handlers.length != 0;
    }

    /**
     * Calls every handler with {@code event}, in subscription order, on the calling thread: no hop,
     * no queue, so a handler runs inside the vanilla or mod code path that fired the hook and must
     * be as cheap as that path allows. Never throws. Call sites must keep the {@link
     * #hasSubscribers()} guard: it is what makes the idle cost one volatile read and no event
     * allocation, and {@code fire} itself does not check it.
     */
    @SuppressWarnings("unchecked")
    public void fire(E event) {
        for (Consumer<?> handler : handlers) {
            try {
                ((Consumer<E>) handler).accept(event);
            } catch (Throwable t) {
                logger.log(
                        System.Logger.Level.ERROR,
                        "A handler of hook " + name + " failed; isolated",
                        t);
            }
        }
    }

    private void remove(Consumer<?> handler) {
        Consumer<?>[] current = handlers;
        for (int i = 0; i < current.length; i++) {
            if (current[i] == handler) {
                if (current.length == 1) {
                    handlers = NONE;
                } else {
                    Consumer<?>[] next = new Consumer<?>[current.length - 1];
                    System.arraycopy(current, 0, next, 0, i);
                    System.arraycopy(current, i + 1, next, i, current.length - i - 1);
                    handlers = next;
                }
                return;
            }
        }
    }
}
