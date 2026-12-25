// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.event;

/** Wherever listeners live; the runtime only needs to drop those of a plugin it cleans up. */
public interface ListenerRegistry {

    /** Removes every registration owned by {@code owner}, a plugin's failure boundary. */
    void unregisterAll(Object owner);
}
