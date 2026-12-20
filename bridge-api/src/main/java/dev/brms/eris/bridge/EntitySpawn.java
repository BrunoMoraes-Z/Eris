// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * An entity is about to be added to a world, fired on the main thread. The binding may cancel it.
 * NeoForge: {@code EntityJoinLevelEvent} (cancellable). The platform skips players, and sets {@link
 * #loadedFromDisk()} for entities read from a saved chunk; the binding fires Bukkit's {@code
 * EntitySpawnEvent} only for new entities, as Paper does. Confined to the main thread like {@link
 * PlayerChat}.
 */
public final class EntitySpawn implements Vetoable {

    private final EntityBridge entity;
    private final boolean loadedFromDisk;
    private final boolean vetoed;
    private boolean cancelled;

    /**
     * Creates the payload for an event a mod cancelled when {@code vetoed} is true (ADR-028). A
     * vetoed payload starts cancelled; the platform discards whatever the plugins do to it.
     */
    public EntitySpawn(EntityBridge entity, boolean loadedFromDisk, boolean vetoed) {
        this.entity = entity;
        this.loadedFromDisk = loadedFromDisk;
        this.vetoed = vetoed;
        this.cancelled = vetoed;
    }

    /** Creates the payload for an event no mod cancelled ({@code vetoed = false}). */
    public EntitySpawn(EntityBridge entity, boolean loadedFromDisk) {
        this(entity, loadedFromDisk, false);
    }

    public EntityBridge entity() {
        return entity;
    }

    public boolean loadedFromDisk() {
        return loadedFromDisk;
    }

    /**
     * Whether a mod cancelled the NeoForge event before the bridge ran (ADR-028). When true the
     * game action stays cancelled whatever a plugin writes to this payload: the platform applies
     * nothing. Set at construction, so it is safe to read from the main thread only like the rest
     * of the payload.
     */
    @Override
    public boolean vetoed() {
        return vetoed;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
