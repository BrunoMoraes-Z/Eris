// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;
import java.util.UUID;

/**
 * What a dropped item has beyond an entity (Bukkit {@code Item},
 * ADR-072 Amendment A), a mod's subclass included. Like {@link RaiderBridge} it stands for the
 * entity. A read answers from the game object, also when the entity is dead or removed, and never
 * with a made-up value; a write to one that is gone does nothing.
 * The stack and the pickup delay are in {@link ItemBridge}; a delay of 32767 never ends, which is
 * Bukkit's {@code canPlayerPickup() == false}.
 */
public interface DroppedItemBridge {

    /** The {@link #age()} of an item that never vanishes. */
    int UNLIMITED_AGE = -32768;

    /** The one player who may pick it up; empty for everyone (racy snapshot). */
    @AnyThread
    Optional<UUID> owner();

    @MainThread
    void setOwner(Optional<UUID> owner);

    /** Who threw it, a player or a mob; empty when nobody did (racy snapshot). */
    @AnyThread
    Optional<UUID> thrower();

    @MainThread
    void setThrower(Optional<UUID> thrower);

    /** What it takes until fire or a blast destroys it, 5 for a new one (racy snapshot). */
    @AnyThread
    int health();

    /** Sets {@link #health()}; 0 or less destroys the item as the game would. */
    @MainThread
    void setHealth(int health);

    /** The ticks that count towards its end, or {@link #UNLIMITED_AGE} (racy snapshot). */
    @AnyThread
    int age();

    @MainThread
    void setAge(int ticks);

    /** Whether plugins let mobs take it (racy snapshot). True unless one forbade it. */
    @AnyThread
    boolean mobsMayTake();

    /**
     * Sets {@link #mobsMayTake()}. With {@code false} a mob leaves it, a mod's included when it
     * looks for items as the game's mobs do; {@code true} only withdraws that. Not saved, as on
     * Paper, and it acts only while plugins run.
     */
    @MainThread
    void setMobsMayTake(boolean may);
}
