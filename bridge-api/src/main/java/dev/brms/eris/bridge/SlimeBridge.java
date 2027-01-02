// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * What a slime has beyond a mob (Bukkit {@code Slime}, ADR-071 "Mob data"), a magma cube and a
 * mod's subclass included. Like {@link RaiderBridge} it stands for the entity and resolves the game
 * object on each call. A read also answers for a slime that is dead or removed while its object
 * exists; after that it answers 0 or {@code true}. A write to a slime that is gone does nothing.
 */
public interface SlimeBridge {

    /** The size, 1 for the smallest (racy snapshot); 0 once the game object is gone. */
    @AnyThread
    int size();

    /**
     * Sets the size through the game's own setter, which also sets health, speed, damage and
     * experience for it and limits it to 1 to 127. A slime that lives is healed in full, as on
     * Paper.
     */
    @MainThread
    void setSize(int size);

    /** Whether the slime moves about by itself (racy snapshot). True unless a plugin forbade it. */
    @AnyThread
    boolean canWander();

    /**
     * Sets {@link #canWander()}. {@code false} keeps the slime where it is: it neither jumps about,
     * turns, swims nor attacks by itself. Only Paper has this state; it is saved with the entity
     * under Paper's key, only when {@code false}, and has an effect only while plugins run.
     */
    @MainThread
    void setWander(boolean wander);
}
