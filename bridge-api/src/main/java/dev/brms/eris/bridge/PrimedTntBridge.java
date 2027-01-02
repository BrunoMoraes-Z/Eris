// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * What primed TNT has beyond an entity (Bukkit {@code TNTPrimed}, ADR-072 Amendment A), a mod's
 * subclass included. Like {@link RaiderBridge} it stands for the entity. A read answers from the
 * game object, also when the entity is dead or removed, and never with a made-up value; a write to
 * one that is gone does nothing. Who lit it is {@link EntityBridge#primedBy()}.
 */
public interface PrimedTntBridge {

    /** The ticks until it explodes (racy snapshot). */
    @AnyThread
    int fuse();

    @MainThread
    void setFuse(int ticks);

    /** Sets {@link EntityBridge#primedBy()} to a living entity; {@code null} for nobody. */
    @MainThread
    void setSource(EntityBridge source);

    /** The block it is drawn as, in the form of {@link WorldBridge#blockState}. */
    @AnyThread
    String state();

    /**
     * @throws IllegalArgumentException when the state is unknown
     */
    @MainThread
    void setState(String state);

    /** The power it will explode with: the game's 4 unless a plugin set another. */
    @AnyThread
    float power();

    /**
     * Sets {@link #power()}. It is what {@link ExplosionPrime} then starts from. Not saved, as on
     * Paper, and it acts only while plugins run. TNT of a mod that explodes by its own code is not
     * changed.
     */
    @MainThread
    void setPower(float power);

    /** Whether it will leave fire: not in the game, unless a plugin set it. */
    @AnyThread
    boolean incendiary();

    /** Sets {@link #incendiary()}, as {@link #setPower}. */
    @MainThread
    void setIncendiary(boolean incendiary);
}
