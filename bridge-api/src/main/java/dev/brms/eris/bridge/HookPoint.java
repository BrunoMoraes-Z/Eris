// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * A point in the game where the platform notifies the plugin binding. The platform fires it; the
 * binding subscribes. With no subscriber a hook costs one volatile read and allocates nothing, and
 * callers must check {@link #hasSubscribers()} before building the event object.
 *
 * @param <E> the event type
 */
public interface HookPoint<E> {

    /**
     * Subscribes a handler that is never called for an event a mod already cancelled. Defined as
     * {@code subscribe(handler, () -> false)} (ADR-028). Handlers run on the thread that fires the
     * hook: the main thread, unless the hook point's own documentation says otherwise.
     */
    @AnyThread
    default Subscription subscribe(Consumer<? super E> handler) {
        return subscribe(handler, () -> false);
    }

    /**
     * Subscribes a handler that is also called for events a mod already cancelled (payloads whose
     * {@code vetoed()} is true) while {@code wantsCancelled} answers true. The supplier is polled
     * once per event on the thread that fires the hook, so it must be a cheap volatile read that
     * allocates nothing and never throws. The subscription may be made and closed from any thread;
     * handlers run on the firing thread (ADR-028).
     */
    @AnyThread
    Subscription subscribe(Consumer<? super E> handler, BooleanSupplier wantsCancelled);

    /**
     * True while at least one subscriber's {@code wantsCancelled} supplier answers true. The
     * platform checks it before building a payload for an event a mod already cancelled. Cost: one
     * volatile read of the subscriber snapshot plus one call per subscriber's supplier (each is a
     * map lookup and a volatile read in the Paper binding; typically one subscriber, two suppliers
     * for a few hooks). It allocates nothing (ADR-028).
     */
    @AnyThread
    boolean wantsCancelled();

    /**
     * Whether at least one handler is subscribed. Implementations answer with a single volatile
     * read and allocate nothing, so this is the only cost of a hook on a server without plugins.
     */
    @AnyThread
    boolean hasSubscribers();

    /**
     * A hook point that never has a subscriber and ignores every subscription. It is the default of
     * hook points added after the first release of an interface, so an older implementation keeps
     * compiling and simply never fires them (ADR-031 Amendment B). Stateless and shared.
     */
    @SuppressWarnings("unchecked")
    @AnyThread
    static <E> HookPoint<E> none() {
        return (HookPoint<E>) NoHookPoint.INSTANCE;
    }
}
