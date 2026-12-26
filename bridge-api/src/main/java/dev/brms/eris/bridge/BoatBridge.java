// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * What a boat has beyond an entity (Bukkit {@code Boat}, ADR-062), a mod's boat included. Like
 * {@link MinecartBridge} it stands for the entity, not for one game object: every call resolves the
 * live boat. Once it is gone a read answers the default named here and a write does nothing.
 *
 * <p>Paper's speed, deceleration and work-on-land settings are not here: nothing in Paper 1.21.1
 * reads them, so the binding stores them and the platform has nothing to do.
 */
public interface BoatBridge {

    /** Where the boat is, with the names of Bukkit's {@code Boat.Status}. */
    enum Status {
        NOT_IN_WORLD,
        IN_WATER,
        UNDER_WATER,
        UNDER_FLOWING_WATER,
        ON_LAND,
        IN_AIR
    }

    /**
     * The game's name of the wood, for example {@code oak} or {@code bamboo}; {@code oak} when the
     * boat is gone (racy snapshot). NeoForge lets mods add values, so any name may come back, and a
     * mod's own boat class may keep its wood elsewhere and answer {@code oak} here.
     */
    @AnyThread
    String variant();

    /**
     * Sets the wood by the name {@link #variant()} uses.
     *
     * @throws IllegalArgumentException when the game has no such value; nothing changes then
     */
    @MainThread
    void setVariant(String name);

    /**
     * Where the boat is now; {@link Status#NOT_IN_WORLD} for one that is not in a world or is gone.
     * Looks at the blocks around the boat when the game has not done so yet.
     */
    @MainThread
    Status status();

    /**
     * The key of the item the boat drops as, a mod's item for a mod's boat; {@code
     * minecraft:oak_boat} when gone.
     */
    @AnyThread
    String itemKey();
}
