// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Hook points of shooting and of what projectiles do where they land (ADR-065), reached through
 * {@link EntityHooks#projectiles()}. All fire on the main thread, after every mod had its say, so a
 * cancel is final and what a mod refused fires nothing. Each is subscribed only while a plugin
 * listens to a matching Bukkit event. The launch itself is {@link EntityHooks#spawn()}.
 */
public interface ProjectileHooks {

    /** A projectile is about to act on what it hit. Every source, mod projectiles included. */
    @AnyThread
    default HookPoint<ProjectileHit> hit() {
        return HookPoint.none();
    }

    /** A real player or a mob is about to shoot a bow or a crossbow. */
    @AnyThread
    default HookPoint<EntityShootBow> shootBow() {
        return HookPoint.none();
    }

    /** A splash potion is about to act on the entities around it. Every source. */
    @AnyThread
    default HookPoint<PotionSplash> potionSplash() {
        return HookPoint.none();
    }

    /** A lingering potion is about to leave its cloud. Every source. */
    @AnyThread
    default HookPoint<LingeringSplash> lingeringSplash() {
        return HookPoint.none();
    }

    /** A target block was hit (ADR-071). */
    @AnyThread
    default HookPoint<TargetHit> targetHit() {
        return HookPoint.none();
    }

    /** A bottle of experience broke (ADR-071). */
    @AnyThread
    default HookPoint<ExpBottle> expBottle() {
        return HookPoint.none();
    }

    /** A water bottle splashes (ADR-071). */
    @AnyThread
    default HookPoint<WaterSplash> waterSplash() {
        return HookPoint.none();
    }

    /** The instance without any event. */
    @AnyThread
    static ProjectileHooks none() {
        return new ProjectileHooks() {};
    }
}
