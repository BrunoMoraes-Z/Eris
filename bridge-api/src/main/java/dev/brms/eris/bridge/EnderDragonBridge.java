// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * What an ender dragon has beyond a mob (Bukkit {@code EnderDragon}, ADR-071 "Mob data"), a mod's
 * subclass included. Like {@link RaiderBridge} it stands for the entity. A read also answers for a
 * dragon that is dead or removed while its game object exists; after that it is empty or 0. A write
 * to a dragon that is gone does nothing.
 */
public interface EnderDragonBridge {

    /**
     * The phase, named as in {@link DragonPhase#newPhase()} (racy snapshot). Empty when the game
     * object is gone and for a phase of a mod.
     */
    @AnyThread
    Optional<String> phase();

    /**
     * Changes the phase through the game's own phase manager, so {@link MobHooks#dragonPhase()} is
     * asked once and may refuse or change it. A name the platform does not know is ignored.
     */
    @MainThread
    void setPhase(String phase);

    /** The ticks the dragon has been dying, 0 while it lives (racy snapshot). */
    @AnyThread
    int deathTicks();

    /**
     * The boss bar of the dragon's fight, empty for a dragon that belongs to none (outside the End,
     * or spawned beside the fight). The fight owns it: it writes the progress and the viewers again
     * as it runs.
     */
    @AnyThread
    Optional<BossBarBridge> bossBar();
}
