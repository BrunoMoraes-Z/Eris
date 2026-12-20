// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.event;

import dev.brms.eris.plugin.boundary.FailureBoundary;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Dispatches events to registered listeners.
 *
 * <p>Registrations live in one copy-on-write array per event type, sorted by priority (stable for
 * equal priorities). Dispatch reads the array once and never locks; with no listeners it performs a
 * {@link ClassValue} lookup and a length check and allocates nothing. Every handler call goes
 * through the registering plugin's {@link FailureBoundary}.
 *
 * <p>Events are matched by exact class: the binding maps an event to the class that owns its
 * handler list (Bukkit's "registration class") before calling {@link #post(Class, Object)}.
 */
public final class EventBus {

    /** Tells the bus whether an event is cancelled, for {@code ignoreCancelled} registrations. */
    @FunctionalInterface
    public interface CancellationProbe {
        boolean isCancelled(Object event);
    }

    /** One listener registration. */
    public static final class Registration {
        private final Object owner;
        private final int priority;
        private final boolean ignoreCancelled;
        private final FailureBoundary boundary;
        private final EventInvoker invoker;

        Registration(
                Object owner,
                int priority,
                boolean ignoreCancelled,
                FailureBoundary boundary,
                EventInvoker invoker) {
            this.owner = owner;
            this.priority = priority;
            this.ignoreCancelled = ignoreCancelled;
            this.boundary = boundary;
            this.invoker = invoker;
        }

        public Object owner() {
            return owner;
        }

        public int priority() {
            return priority;
        }
    }

    private static final Registration[] NONE = new Registration[0];

    private static final class Slot {
        volatile Registration[] registrations = NONE;

        /** True while a registration has {@code ignoreCancelled=false} (ADR-028). */
        volatile boolean cancelAware;
    }

    private final CancellationProbe probe;
    private final List<Slot> slots = new CopyOnWriteArrayList<>();
    private final ClassValue<Slot> byType =
            new ClassValue<>() {
                @Override
                protected Slot computeValue(Class<?> type) {
                    Slot slot = new Slot();
                    slots.add(slot);
                    return slot;
                }
            };

    public EventBus(CancellationProbe probe) {
        this.probe = probe;
    }

    /**
     * Registers a listener.
     *
     * @param type the registration class of the event
     * @param owner whoever owns the registration (a plugin); used by {@link #unregisterAll}
     * @param priority lower runs first
     * @param ignoreCancelled skip the handler for events the probe reports as cancelled
     * @param boundary the owner's failure boundary
     * @param invoker the handler
     */
    public Registration register(
            Class<?> type,
            Object owner,
            int priority,
            boolean ignoreCancelled,
            FailureBoundary boundary,
            EventInvoker invoker) {
        Registration registration =
                new Registration(owner, priority, ignoreCancelled, boundary, invoker);
        Slot slot = byType.get(type);
        synchronized (slot) {
            Registration[] old = slot.registrations;
            int index = old.length;
            while (index > 0 && old[index - 1].priority > priority) {
                index--;
            }
            Registration[] next = new Registration[old.length + 1];
            System.arraycopy(old, 0, next, 0, index);
            next[index] = registration;
            System.arraycopy(old, index, next, index + 1, old.length - index);
            slot.registrations = next;
            if (!ignoreCancelled) {
                slot.cancelAware = true;
            }
        }
        return registration;
    }

    /** Removes every registration owned by {@code owner}. */
    public void unregisterAll(Object owner) {
        for (Slot slot : slots) {
            synchronized (slot) {
                Registration[] old = slot.registrations;
                if (old.length == 0) {
                    continue;
                }
                List<Registration> kept = new ArrayList<>(old.length);
                for (Registration r : old) {
                    if (r.owner != owner) {
                        kept.add(r);
                    }
                }
                if (kept.size() != old.length) {
                    slot.registrations = kept.toArray(NONE);
                    boolean aware = false;
                    for (Registration r : kept) {
                        aware |= !r.ignoreCancelled;
                    }
                    slot.cancelAware = aware;
                }
            }
        }
    }

    /** Whether any listener is registered for {@code type}. Cheap; call before building events. */
    public boolean hasListeners(Class<?> type) {
        return byType.get(type).registrations.length != 0;
    }

    /**
     * Whether any listener for {@code type} has {@code ignoreCancelled=false}, i.e. would run for
     * an event a mod already cancelled (ADR-028). One volatile read.
     */
    public boolean hasCancelAwareListeners(Class<?> type) {
        return byType.get(type).cancelAware;
    }

    /**
     * Dispatches an event a mod already vetoed (ADR-028). The caller has marked it cancelled. After
     * every handler, if the probe reports the event as not cancelled, {@code recancel} is called,
     * so a plugin can never leave a mod's veto lifted for the listeners after it. A handler that
     * throws is isolated by its failure boundary before the check, so the recancel never hides it.
     * {@code ignoreCancelled=true} listeners are skipped, as the event always reads cancelled.
     */
    public void postVetoed(Class<?> type, Object event, Consumer<Object> recancel) {
        Registration[] registrations = byType.get(type).registrations;
        for (Registration r : registrations) {
            if (r.ignoreCancelled && probe.isCancelled(event)) {
                continue;
            }
            r.boundary.invoke(r.invoker, event);
            if (!probe.isCancelled(event)) {
                recancel.accept(event);
            }
        }
    }

    /** Dispatches {@code event} to the listeners registered for its exact class. */
    public void post(Object event) {
        post(event.getClass(), event);
    }

    /** Dispatches {@code event} to the listeners registered for {@code type}. */
    public void post(Class<?> type, Object event) {
        Registration[] registrations = byType.get(type).registrations;
        for (Registration r : registrations) {
            if (r.ignoreCancelled && probe.isCancelled(event)) {
                continue;
            }
            r.boundary.invoke(r.invoker, event);
        }
    }

    /** The registrations for {@code type} in dispatch order; for tests and diagnostics. */
    public List<Registration> registrations(Class<?> type) {
        return List.copyOf(Arrays.asList(byType.get(type).registrations));
    }
}
