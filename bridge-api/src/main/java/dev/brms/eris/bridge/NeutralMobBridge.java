// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;
import java.util.UUID;

/**
 * The anger of a mob that attacks only when provoked: a zombified piglin, a wolf, a bee, an
 * enderman, an iron golem, a mod's own (the game's {@code NeutralMob}; Bukkit {@code PigZombie},
 * ADR-072 Amendment A). Reads answer from the game object, also when the mob is gone; writes to one
 * that is gone do nothing.
 */
public interface NeutralMobBridge {

    /** The ticks it stays angry, 0 when it is calm (racy snapshot). */
    @AnyThread
    int angerTicks();

    /** Sets {@link #angerTicks()}. Without a target in sight the mob may calm down again. */
    @MainThread
    void setAngerTicks(int ticks);

    /** At whom it is angry (racy snapshot). */
    @AnyThread
    Optional<UUID> angryAt();

    @MainThread
    void setAngryAt(Optional<UUID> entity);
}
