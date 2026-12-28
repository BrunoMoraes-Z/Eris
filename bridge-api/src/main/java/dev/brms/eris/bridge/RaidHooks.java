// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Hook points of raids (ADR-070), reached through {@link WorldHooks#raids()}. All fire on the main
 * thread.
 */
public interface RaidHooks {

    /** A player is about to start a raid or to add omen to one. */
    @AnyThread
    default HookPoint<RaidTrigger> trigger() {
        return HookPoint.none();
    }

    /** A raid spawned a wave. */
    @AnyThread
    default HookPoint<RaidWave> wave() {
        return HookPoint.none();
    }

    /** A raid ended in victory or loss. */
    @AnyThread
    default HookPoint<RaidFinish> finish() {
        return HookPoint.none();
    }

    /** A raid is about to stop. */
    @AnyThread
    default HookPoint<RaidStop> stop() {
        return HookPoint.none();
    }

    /** The instance without any event. */
    @AnyThread
    static RaidHooks none() {
        return new RaidHooks() {};
    }
}
