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

    private ErisRegisteredListener(
            Listener listener,
            EventExecutor executor,
            EventPriority priority,
            Plugin plugin,
            boolean ignoreCancelled,
            FailureBoundary boundary) {
        super(listener, executor, priority, plugin, ignoreCancelled);
        this.boundary = boundary;
    }

    /** An {@code @EventHandler} method, bound as {@code invoker}, that takes {@code parameter}. */
    static ErisRegisteredListener handler(
            Listener listener,
            Class<?> parameter,
            EventInvoker invoker,
            EventPriority priority,
            Plugin plugin,
            boolean ignoreCancelled,
            FailureBoundary boundary) {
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
                listener, executor, priority, plugin, ignoreCancelled, boundary);
    }

    /** The plugin's own executor, from {@code registerEvent}, for events of {@code type}. */
    static ErisRegisteredListener executor(
            Listener listener,
            Class<?> type,
            EventExecutor executor,
            EventPriority priority,
            Plugin plugin,
            boolean ignoreCancelled,
            FailureBoundary boundary) {
        EventExecutor filtered =
                (target, event) -> {
                    if (type.isInstance(event)) {
                        executor.execute(target, event);
                    }
                };
        return new ErisRegisteredListener(
                listener, filtered, priority, plugin, ignoreCancelled, boundary);
    }

    FailureBoundary boundary() {
        return boundary;
    }

    @Override
    public void invoke(Object event) throws Throwable {
        try {
            callEvent((Event) event);
        } catch (HandlerException wrapped) {
            throw wrapped.getCause(); // the boundary logs what the handler threw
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
