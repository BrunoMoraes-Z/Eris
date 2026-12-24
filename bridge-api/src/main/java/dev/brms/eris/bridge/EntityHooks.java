// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** Entity hook points (M2 basics). All fire on the main thread. */
public interface EntityHooks {

    @AnyThread
    HookPoint<EntitySpawn> spawn();

    @AnyThread
    HookPoint<EntityDeath> death();

    /** Game-originated teleports only; see {@link EntityTeleport}. */
    @AnyThread
    HookPoint<EntityTeleport> teleport();

    /** A real player is about to place a painting or an item frame (ADR-039). */
    @AnyThread
    default HookPoint<HangingPlace> hangingPlace() {
        return HookPoint.none();
    }

    /** A painting or an item frame is about to break (ADR-039). Every source. */
    @AnyThread
    default HookPoint<HangingBreak> hangingBreak() {
        return HookPoint.none();
    }

    /** Damage is about to act on a frame's item, a crystal or a stand (ADR-039). Every source. */
    @AnyThread
    default HookPoint<ObjectDamage> objectDamage() {
        return HookPoint.none();
    }

    /** A living entity is about to regain health (ADR-043). Every source. */
    @AnyThread
    default HookPoint<HealthRegain> regainHealth() {
        return HookPoint.none();
    }

    /** A real player or a dispenser is about to shear an entity (ADR-043). */
    @AnyThread
    default HookPoint<EntityShear> shear() {
        return HookPoint.none();
    }
}
