// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** A living entity (mob, animal, player). Thread rules as in {@link EntityBridge}. */
public interface LivingEntityBridge extends EntityBridge {

    /** Current health in half hearts (racy snapshot). */
    @AnyThread
    double health();

    /** Maximum health, the value of the max-health attribute (racy snapshot). */
    @AnyThread
    double maxHealth();

    /**
     * Sets the health, clamped to {@code [0, maxHealth()]}. Zero kills the entity through the
     * game's normal death path, so mods and the death hook see it.
     */
    @MainThread
    void setHealth(double health);
}
