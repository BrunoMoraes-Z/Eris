// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Hook points of effects, blasts and pushes (ADR-071), reached through {@link
 * EntityHooks#combat()}. All fire on the server thread. Each is subscribed only while a plugin
 * listens to a matching Bukkit event.
 */
public interface CombatHooks {

    /** A potion effect changes. */
    @AnyThread
    default HookPoint<PotionEffectChange> effect() {
        return HookPoint.none();
    }

    /** A cloud acts. */
    @AnyThread
    default HookPoint<CloudApply> cloudApply() {
        return HookPoint.none();
    }

    /** An entity is about to explode. */
    @AnyThread
    default HookPoint<ExplosionPrime> explosionPrime() {
        return HookPoint.none();
    }

    /** A firework explodes. */
    @AnyThread
    default HookPoint<FireworkExplode> fireworkExplode() {
        return HookPoint.none();
    }

    /** An entity is pushed. */
    @AnyThread
    default HookPoint<Knockback> knockback() {
        return HookPoint.none();
    }

    /** A player's velocity is sent. */
    @AnyThread
    default HookPoint<PlayerVelocity> velocity() {
        return HookPoint.none();
    }

    /** A death may be prevented. */
    @AnyThread
    default HookPoint<Resurrect> resurrect() {
        return HookPoint.none();
    }

    /** Arrows in a body change. */
    @AnyThread
    default HookPoint<BodyArrows> bodyArrows() {
        return HookPoint.none();
    }

    /** The instance without any event. */
    @AnyThread
    static CombatHooks none() {
        return new CombatHooks() {};
    }
}
