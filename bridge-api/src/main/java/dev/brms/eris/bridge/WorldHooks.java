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
}
