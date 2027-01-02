// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * What a falling block has beyond an entity (Bukkit {@code FallingBlock},
 * ADR-072 Amendment A), a mod's subclass included. Like {@link RaiderBridge} it stands for the
 * entity. A read answers from the game object, also when the entity is dead or removed, and never
 * with a made-up value; a write to one that is gone does nothing.
 * {@link EntityBridge#dropsItem()} is the switch Bukkit calls {@code getDropItem}.
 */
public interface FallingBlockBridge {

    /** The block, in the form of {@link WorldBridge#blockState} (racy snapshot). */
    @AnyThread
    String state();

    /**
     * Changes the block. The data of a block entity it carries is dropped when the block is another
     * one, so that a chest's items do not end up in something else.
     *
     * @throws IllegalArgumentException when the state is unknown
     */
    @MainThread
    void setState(String state);

    /** Whether it vanishes on landing, neither placed nor dropped (racy snapshot). */
    @AnyThread
    boolean cancelsDrop();

    @MainThread
    void setCancelsDrop(boolean cancels);

    /** Whether it hurts what it falls on (racy snapshot). */
    @AnyThread
    boolean hurtsEntities();

    @MainThread
    void setHurtsEntities(boolean hurts);

    /** The damage for each block fallen (racy snapshot). */
    @AnyThread
    float damagePerBlock();

    /** Sets {@link #damagePerBlock()} alone. */
    @MainThread
    void setDamagePerBlock(float damage);

    /** The most damage it does (racy snapshot). */
    @AnyThread
    int maxDamage();

    /** Sets {@link #maxDamage()} alone. */
    @MainThread
    void setMaxDamage(int damage);
}
