// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * What a creeper has beyond a monster (Bukkit {@code Creeper},
 * ADR-072 Amendment A), a mod's subclass included. Like {@link RaiderBridge} it stands for the
 * entity. A read answers from the game object, also when the entity is dead or removed, and never
 * with a made-up value; a write to one that is gone does nothing.
 */
public interface CreeperBridge {

    /** Whether lightning charged it (racy snapshot). */
    @AnyThread
    boolean powered();

    /** Sets {@link #powered()} and asks nobody: the event of a plugin's call is the binding's. */
    @MainThread
    void setPowered(boolean powered);

    /** The ticks it has been swelling (racy snapshot). */
    @AnyThread
    int fuse();

    @MainThread
    void setFuse(int ticks);

    /** The ticks of swelling after which it explodes (racy snapshot). */
    @AnyThread
    int maxFuse();

    @MainThread
    void setMaxFuse(int ticks);

    /** The radius without the charge (racy snapshot). */
    @AnyThread
    int explosionRadius();

    @MainThread
    void setExplosionRadius(int radius);

    /** Whether it was lit and explodes whatever happens (racy snapshot). */
    @AnyThread
    boolean ignited();

    @MainThread
    void setIgnited(boolean ignited);

    /**
     * Who lit it with an item, or the entity a plugin named. The game does not keep it: it is known
     * from the click on while plugins run, and not saved.
     */
    @MainThread
    Optional<EntityBridge> igniter();

    /** Names the igniter and lights it; {@code null} for nobody. */
    @MainThread
    void ignite(EntityBridge igniter);

    /** Explodes at once, through the game. */
    @MainThread
    void explode();
}
