// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.event;

/**
 * Calls one listener method with an event. Each instance is a hidden class around a method handle
 * (see {@link ListenerInvokers}), so the call is a direct invocation, not reflection. Visible to
 * plugin class loaders through the plugin layer.
 */
@FunctionalInterface
public interface EventInvoker {
    void invoke(Object event) throws Throwable;
}
