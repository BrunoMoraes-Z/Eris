// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * What a wither has beyond a monster (Bukkit {@code Wither},
 * ADR-072 Amendment A), a mod's subclass included. Like {@link RaiderBridge} it stands for the
 * entity. A read answers from the game object, also when the entity is dead or removed, and never
 * with a made-up value; a write to one that is gone does nothing.
 */
public interface WitherBridge {

    /** Whether it is armoured against arrows, as it is at half its health or less. */
    @AnyThread
    boolean charged();

    /** The ticks left of the time after its making in which nothing hurts it (racy snapshot). */
    @AnyThread
    int invulnerableTicks();

    @MainThread
    void setInvulnerableTicks(int ticks);

    /** Starts that time anew, as at its making, with its bar at zero. */
    @MainThread
    void startInvulnerability();

    /** What a head aims at: 0 the centre, 1 the left, 2 the right. */
    @MainThread
    Optional<EntityBridge> headTarget(int head);

    /** Sets {@link #headTarget}; {@code null} for nothing. The game may choose again. */
    @MainThread
    void changeHeadTarget(int head, LivingEntityBridge target);

    /** Its boss bar. The wither writes the progress and the viewers again as it lives. */
    @AnyThread
    Optional<BossBarBridge> bossBar();
}
