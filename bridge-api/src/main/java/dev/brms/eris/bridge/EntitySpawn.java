// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * An entity is about to be added to a world, fired on the main thread. The binding may cancel it.
 * NeoForge: {@code EntityJoinLevelEvent} (cancellable). The platform skips players, and sets {@link
 * #loadedFromDisk()} for entities read from a saved chunk; the binding fires Bukkit's {@code
 * EntitySpawnEvent} only for new entities, as Paper does. Confined to the main thread like {@link
 * PlayerChat}.
 */
public final class EntitySpawn {

    private final EntityBridge entity;
    private final boolean loadedFromDisk;
    private boolean cancelled;

    public EntitySpawn(EntityBridge entity, boolean loadedFromDisk) {
        this.entity = entity;
        this.loadedFromDisk = loadedFromDisk;
    }

    public EntityBridge entity() {
        return entity;
    }

    public boolean loadedFromDisk() {
        return loadedFromDisk;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
