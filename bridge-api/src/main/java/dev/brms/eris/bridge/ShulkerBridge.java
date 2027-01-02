// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * What a shulker has beyond a mob (Bukkit {@code Shulker}, ADR-071 "Mob data"), a mod's subclass
 * included. Like {@link RaiderBridge} it stands for the entity. A read also answers for a shulker
 * that is dead or removed while its game object exists; after that it is empty, 0 or {@link
 * BlockSide#DOWN}. A write to a shulker that is gone does nothing.
 */
public interface ShulkerBridge {

    /**
     * The serialized name of the game's {@code DyeColor}, such as {@code light_blue}; empty for a
     * shulker that is not dyed, which Bukkit answers as {@code null} (racy snapshot).
     */
    @AnyThread
    Optional<String> color();

    /** Sets {@link #color()}; {@code null} takes the dye off, an unknown name is ignored. */
    @MainThread
    void setColor(String color);

    /** How far the shell is open, 0 to 100 (racy snapshot). */
    @AnyThread
    int peek();

    /**
     * Sets {@link #peek()} through the game's own setter, with its armour, sound and game event.
     * Limited to 0 to 100; the shulker's own behaviour sets it again.
     */
    @MainThread
    void setPeek(int percent);

    /** The side of the shulker that holds on to a block (racy snapshot). */
    @AnyThread
    BlockSide attachedFace();

    /**
     * Sets {@link #attachedFace()}; without a block there the shulker teleports, as in the game.
     */
    @MainThread
    void setAttachedFace(BlockSide side);
}
