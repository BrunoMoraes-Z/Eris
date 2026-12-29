// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * An entity is about to be added to a world, fired on the main thread. The binding may cancel it.
 * NeoForge: {@code EntityJoinLevelEvent} (cancellable). The platform skips players, and sets {@link
 * #loadedFromDisk()} for entities read from a saved chunk; the binding fires Bukkit's {@code
 * EntitySpawnEvent} only for new entities, as Paper does. An entity that only changes dimension, an
 * item entity without a stack and one that NeoForge replaces by the item's own entity do not come
 * here (ADR-044). Confined to the main thread like {@link PlayerChat}.
 */
public final class EntitySpawn implements Vetoable {

    private final EntityBridge entity;
    private final boolean loadedFromDisk;
    private final boolean vetoed;
    private final boolean item;
    private final SpawnSource origin;
    private boolean cancelled;

    /**
     * Creates the payload for an event a mod cancelled when {@code vetoed} is true (ADR-028). A
     * vetoed payload starts cancelled; the platform discards whatever the plugins do to it.
     */
    public EntitySpawn(EntityBridge entity, boolean loadedFromDisk, boolean vetoed) {
        this(entity, loadedFromDisk, vetoed, false);
    }

    /** As above; {@code item} says that the entity is a dropped item (ADR-044). */
    public EntitySpawn(EntityBridge entity, boolean loadedFromDisk, boolean vetoed, boolean item) {
        this(entity, loadedFromDisk, vetoed, item, null);
    }

    /** As above; {@code origin} says why the entity spawns, {@code null} when unknown (ADR-071). */
    public EntitySpawn(
            EntityBridge entity,
            boolean loadedFromDisk,
            boolean vetoed,
            boolean item,
            SpawnSource origin) {
        this.origin = origin;
        this.entity = entity;
        this.loadedFromDisk = loadedFromDisk;
        this.vetoed = vetoed;
        this.item = item;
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

    /** Why the entity spawns, empty when the platform does not know. */
    public java.util.Optional<SpawnSource> origin() {
        return java.util.Optional.ofNullable(origin);
    }

    /**
     * Whether the entity is a dropped item, a mod's own item entity type included (Bukkit {@code
     * ItemSpawnEvent}). Its stack is read through {@link ItemBridge#entityItem} only when a plugin
     * asks for it: items are the most frequent spawn of the game.
     */
    public boolean item() {
        return item;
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
