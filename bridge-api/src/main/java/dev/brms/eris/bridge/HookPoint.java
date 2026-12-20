// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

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
     * Subscribes a handler. Handlers run on the thread that fires the hook: the main thread, unless
     * the hook point's own documentation says otherwise.
     */
    @AnyThread
    Subscription subscribe(Consumer<? super E> handler);

    /**
     * Whether at least one handler is subscribed. Implementations answer with a single volatile
     * read and allocate nothing, so this is the only cost of a hook on a server without plugins.
     */
    @AnyThread
    boolean hasSubscribers();
}
