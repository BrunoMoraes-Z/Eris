// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.concurrent.RejectedExecutionException;

/**
 * Orders a step of the CONFIGURATION phase behind the inbound packet hops of plugins (ADR-018
 * Amendment D, gap G3). A packet listener that observes a client packet synchronously (ProtocolLib
 * does, for {@code CUSTOM_PAYLOAD}) gets the packet re-injected from the server thread. NeoForge's
 * handler for a later packet would run first, so the platform holds that step and releases it
 * through this port. The port is implemented by the plugin runtime over its scheduler and published
 * to the platform only when plugins exist; the platform treats an absent port as unarmed.
 */
public interface ConfigurationOrderPort {

    /**
     * Runs {@code task} on the server thread, never inline, no earlier than every synchronous
     * plugin task that was already queued when this method was called. The guarantee is FIFO within
     * the plugin scheduler (a task enqueued later never runs before one enqueued earlier, in the
     * same tick or a later one); it says nothing about a plugin whose tasks are dropped (a disabled
     * or blocked owner).
     *
     * <p>The task is owned by the server, not by a plugin, so disabling a plugin does not cancel
     * it. An exception thrown by the task is logged by the scheduler and goes no further.
     *
     * <p>Called from a network thread. Must not block.
     *
     * @param task what to run on the server thread; never {@code null}
     * @throws RejectedExecutionException if the task could not be scheduled (the scheduler is
     *     closed or refuses work); nothing was queued. The caller then runs the step inline and
     *     logs one warning.
     */
    @AnyThread
    void afterPluginInboundHops(Runnable task);
}
