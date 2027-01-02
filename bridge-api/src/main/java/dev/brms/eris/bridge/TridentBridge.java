// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * What a thrown trident has beyond an arrow (Bukkit {@code Trident},
 * ADR-072 Amendment A), a mod's subclass included. Like {@link RaiderBridge} it stands for the
 * entity. A read answers from the game object, also when the entity is dead or removed, and never
 * with a made-up value; a write to one that is gone does nothing.
 */
public interface TridentBridge {

    /**
     * The loyalty it flies back with, 0 to 127 (racy snapshot). The game takes it from the item at
     * the throw; a later change of the item does not change it, nor the other way round.
     */
    @AnyThread
    int loyalty();

    @MainThread
    void setLoyalty(int level);

    /** Whether it shines (racy snapshot). */
    @AnyThread
    boolean glint();

    @MainThread
    void setGlint(boolean glint);

    /** Whether it has hit something and hurts no more (racy snapshot). */
    @AnyThread
    boolean dealtDamage();

    @MainThread
    void setDealtDamage(boolean dealt);
}
