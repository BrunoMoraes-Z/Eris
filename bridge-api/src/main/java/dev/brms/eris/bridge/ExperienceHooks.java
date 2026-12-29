// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Hook points of experience (ADR-071), reached through {@link PlayerHooks#experience()}. All fire
 * on the server thread. Each is subscribed only while a plugin listens to a matching Bukkit event.
 */
public interface ExperienceHooks {

    /** An orb is picked up. */
    @AnyThread
    default HookPoint<ExperiencePickup> pickup() {
        return HookPoint.none();
    }

    /** An orb gives experience. */
    @AnyThread
    default HookPoint<ExperienceGain> gain() {
        return HookPoint.none();
    }

    /** A level changed. */
    @AnyThread
    default HookPoint<LevelChange> level() {
        return HookPoint.none();
    }

    /** The pickup delay is set. */
    @AnyThread
    default HookPoint<ExperienceCooldown> cooldown() {
        return HookPoint.none();
    }

    /** An item is mended. */
    @AnyThread
    default HookPoint<ItemMend> mend() {
        return HookPoint.none();
    }

    /** Orbs merge. */
    @AnyThread
    default HookPoint<OrbMerge> orbMerge() {
        return HookPoint.none();
    }

    /** The instance without any event. */
    @AnyThread
    static ExperienceHooks none() {
        return new ExperienceHooks() {};
    }
}
