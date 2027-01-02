// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * What an arrow or a trident has beyond a projectile (Bukkit {@code AbstractArrow}, ADR-072
 * Amendment A), a mod's subclass included. Like {@link RaiderBridge} it stands for the entity. A
 * read answers from the game object, also when the entity is dead or removed, and never with a
 * made-up value; a write to one that is gone does nothing.
 */
public interface ArrowBridge {

    /** Who may pick it up; the names of the game and of Bukkit are the same but the last. */
    enum Pickup {
        DISALLOWED,
        ALLOWED,
        /** Only a player in creative mode, and no item is given. */
        CREATIVE_ONLY
    }

    /**
     * The item it carries, whole: what a player who picks it up gets, with every component. For a
     * thrown trident it is the trident itself. {@link #pickup()} says whether it is anybody's to
     * have: a plugin that gives it away must look there too.
     */
    @MainThread
    ItemSnapshot item();

    /** Sets {@link #item()}; an empty stack gives the arrow its own default item, as the game. */
    @MainThread
    void setItem(ItemSnapshot item);

    /** The bow, crossbow or trident it was shot with; empty when the game knows none. */
    @MainThread
    Optional<ItemSnapshot> weapon();

    /** Sets {@link #weapon()}, whose enchantments count at the hit. */
    @MainThread
    void setWeapon(Optional<ItemSnapshot> weapon);

    @AnyThread
    Pickup pickup();

    @MainThread
    void setPickup(Pickup pickup);

    /** The damage before speed, critical hits and enchantments (racy snapshot). */
    @AnyThread
    double damage();

    @MainThread
    void setDamage(double damage);

    @AnyThread
    boolean critical();

    @MainThread
    void setCritical(boolean critical);

    /** How many entities it goes through, 0 to 127 (racy snapshot). */
    @AnyThread
    int pierceLevel();

    @MainThread
    void setPierceLevel(int level);

    /** Whether {@link #weapon()} is a crossbow, as the game tells it. */
    @MainThread
    boolean shotFromCrossbow();

    /** Whether it sticks in a block (racy snapshot); the block is the one at its position. */
    @AnyThread
    boolean inBlock();

    /** The ticks it has been stuck; the game removes it at 1200 (racy snapshot). */
    @AnyThread
    int lifetime();

    @MainThread
    void setLifetime(int ticks);

    /** The key of the sound of its hit; a mod's is not a Bukkit constant. */
    @AnyThread
    String hitSound();

    /** Sets {@link #hitSound()}; an unknown key is ignored. */
    @MainThread
    void setHitSound(String soundKey);
}
