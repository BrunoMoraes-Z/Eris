// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

/** The binding's handle on a constructed plugin. Calls are made through the failure boundary. */
public interface PluginInstance {

    /** Runs the plugin's load hook. Called once, after construction, in dependency order. */
    void load() throws Exception;

    /** Enables the plugin. Called on the main thread, in dependency order. */
    void enable() throws Exception;

    /**
     * Releases what the binding registered while the plugin loaded (commands) when the plugin fails
     * before or during enable, without running {@code onDisable}. Idempotent; the default does
     * nothing.
     */
    default void discard() throws Exception {}

    /** Disables the plugin and releases what the binding registered for it (commands, ...). */
    void disable() throws Exception;
}
