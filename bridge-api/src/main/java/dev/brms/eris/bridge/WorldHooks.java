// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** World hook points. All fire on the main thread. */
public interface WorldHooks {

    @AnyThread
    HookPoint<WorldLoad> load();

    @AnyThread
    HookPoint<WorldUnload> unload();

    /** A world is built and has no spawn yet (ADR-068). Default: a hook that never fires. */
    @AnyThread
    default HookPoint<WorldInit> init() {
        return HookPoint.none();
    }

    /** The rain or thunder of a world is about to change (ADR-050). */
    @AnyThread
    default HookPoint<WeatherChange> weather() {
        return HookPoint.none();
    }

    /** A lightning bolt is about to be added to a world (ADR-050). Every source. */
    @AnyThread
    default HookPoint<LightningStrike> lightning() {
        return HookPoint.none();
    }

    /** Portals (ADR-064). Default: hooks that never fire. */
    @AnyThread
    default PortalHooks portals() {
        return PortalHooks.none();
    }

    /** A world is about to be saved (ADR-070). */
    @AnyThread
    default HookPoint<WorldSaving> save() {
        return HookPoint.none();
    }

    /** The time of a world is about to jump (ADR-070). */
    @AnyThread
    default HookPoint<TimeSkip> timeSkip() {
        return HookPoint.none();
    }

    /** The spawn of a world changed (ADR-070). */
    @AnyThread
    default HookPoint<SpawnChanged> spawnChange() {
        return HookPoint.none();
    }

    /** A game rule is about to change (ADR-070). */
    @AnyThread
    default HookPoint<GameRuleChange> gameRule() {
        return HookPoint.none();
    }

    /** A loot table is about to fill a container (ADR-070). */
    @AnyThread
    default HookPoint<LootFill> loot() {
        return HookPoint.none();
    }

    /** A game event is about to be posted (ADR-070). Hot. */
    @AnyThread
    default HookPoint<WorldGameEvent> gameEvent() {
        return HookPoint.none();
    }

    /** Chunks and chunk packets (ADR-070). Default: hooks that never fire. */
    @AnyThread
    default ChunkHooks chunks() {
        return ChunkHooks.none();
    }

    /** World borders (ADR-070). Default: hooks that never fire. */
    @AnyThread
    default BorderHooks border() {
        return BorderHooks.none();
    }

    /** Raids (ADR-070). Default: hooks that never fire. */
    @AnyThread
    default RaidHooks raids() {
        return RaidHooks.none();
    }
}
