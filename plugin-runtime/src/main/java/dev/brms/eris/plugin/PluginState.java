// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

/** Lifecycle state of a discovered plugin. */
public enum PluginState {
    /** Class loader created and instance constructed; {@code onLoad} done. */
    LOADED,
    ENABLED,
    DISABLED,
    /** Rejected or failed; see {@link LoadedPlugin#failure()}. */
    FAILED
}
