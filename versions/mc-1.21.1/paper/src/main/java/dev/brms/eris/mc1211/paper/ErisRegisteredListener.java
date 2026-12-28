// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.plugin.boundary.FailureBoundary;
import dev.brms.eris.plugin.event.EventInvoker;
import org.bukkit.event.Event;
import org.bukkit.event.EventException;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredListener;

/**
 * A registration Eris made in a Bukkit {@code HandlerList} (ADR-042). It is its own {@link
 * EventInvoker}, so dispatch hands it to the plugin's failure boundary without allocating; the call
 * goes through {@link RegisteredListener#callEvent}, exactly what a plugin that calls it gets.
 */
final class ErisRegisteredListener extends RegisteredListener implements EventInvoker {

    private final FailureBoundary boundary;
    private final ServerExceptions exceptions;

    private ErisRegisteredListener(
            Listener listener,
            EventExecutor executor,
            EventPriority priority,
            Plugin plugin,
            boolean ignoreCancelled,
            FailureBoundary boundary,
            ServerExceptions exceptions) {
        super(listener, executor, priority, plugin, ignoreCancelled);
        this.boundary = boundary;
        this.exceptions = exceptions;
    }

    /** An {@code @EventHandler} method, bound as {@code invoker}, that takes {@code parameter}. */
    static ErisRegisteredListener handler(
            Listener listener,
            Class<?> parameter,
            EventInvoker invoker,
            EventPriority priority,
            Plugin plugin,
            boolean ignoreCancelled,
            FailureBoundary boundary,
            ServerExceptions exceptions) {
        EventExecutor executor =
                (ignored, event) -> {
                    if (parameter.isInstance(event)) {
                        try {
                            invoker.invoke(event);
                        } catch (Throwable thrown) {
                            throw new HandlerException(thrown);
                        }
                    }
                };
        return new ErisRegisteredListener(
                listener, executor, priority, plugin, ignoreCancelled, boundary, exceptions);
    }

    /**
     * The plugin's own executor, from {@code registerEvent}. As on Paper ({@code
     * PaperEventManager#registerEvent}), it is not filtered by class: it gets every event of the
     * handler list, sibling classes included.
     */
    static ErisRegisteredListener executor(
            Listener listener,
            EventExecutor executor,
            EventPriority priority,
            Plugin plugin,
            boolean ignoreCancelled,
            FailureBoundary boundary,
            ServerExceptions exceptions) {
        return new ErisRegisteredListener(
                listener, executor, priority, plugin, ignoreCancelled, boundary, exceptions);
    }

    FailureBoundary boundary() {
        return boundary;
    }

    @Override
    public void invoke(Object event) throws Throwable {
        try {
            callEvent((Event) event);
        } catch (HandlerException wrapped) {
            exceptions.eventFailed(this, (Event) event, wrapped);
            throw wrapped.getCause(); // the boundary logs what the handler threw
        } catch (Throwable thrown) {
            exceptions.eventFailed(this, (Event) event, thrown);
            throw thrown;
        }
    }

    /** What a handler method threw, as the {@code EventException} of Paper's executors. */
    private static final class HandlerException extends EventException {

        private static final long serialVersionUID = 1L;

        HandlerException(Throwable cause) {
            super(cause);
        }
    }
}
