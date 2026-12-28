// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A world is about to unload (the bridge object is still readable). Not cancellable, unlike
 * Bukkit's {@code WorldUnloadEvent}: NeoForge's {@code LevelEvent.Unload} cannot be cancelled and
 * Eris does not let plugins keep a world a mod or the server stopped.
 *
 * @param requested a plugin asked for this unload through {@link WorldLifecycle#unload}; the
 *     binding then drops its objects without firing a second {@code WorldUnloadEvent} (ADR-068)
 */
public record WorldUnload(WorldBridge world, boolean requested) {

    /** An unload that no plugin asked for. */
    public WorldUnload(WorldBridge world) {
        this(world, false);
    }
}
