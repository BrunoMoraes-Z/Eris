// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Changes of an entity's state that plugins may refuse (ADR-050). All fire on the main thread,
 * never for a fake player as actor or victim. The payloads are not {@link Vetoable}: they are
 * decided after every mod.
 */
public interface EntityStateHooks {

    /** An entity is about to catch fire. */
    @AnyThread
    default HookPoint<EntityCombust> combust() {
        return HookPoint.none();
    }

    /** A real player is about to tame an animal. */
    @AnyThread
    default HookPoint<EntityTame> tame() {
        return HookPoint.none();
    }

    /** A mob is about to become another one, lightning included. */
    @AnyThread
    default HookPoint<EntityConversion> convert() {
        return HookPoint.none();
    }

    /** A creeper is about to be charged by lightning. */
    @AnyThread
    default HookPoint<CreeperPower> creeperPower() {
        return HookPoint.none();
    }

    /** An entity is about to choose, change or drop its target (ADR-052). Every source. */
    @AnyThread
    default HookPoint<EntityTarget> target() {
        return HookPoint.none();
    }

    /** The instance without any event. */
    @AnyThread
    static EntityStateHooks none() {
        return new EntityStateHooks() {};
    }
}
