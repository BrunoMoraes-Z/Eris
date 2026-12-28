// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Hook points of world borders (ADR-070), reached through {@link WorldHooks#border()}. All fire on
 * the main thread.
 */
public interface BorderHooks {

    /** The center of a border is about to change. */
    @AnyThread
    default HookPoint<BorderCenter> center() {
        return HookPoint.none();
    }

    /** The size of a border is about to change. */
    @AnyThread
    default HookPoint<BorderSize> size() {
        return HookPoint.none();
    }

    /** A moving border stopped. */
    @AnyThread
    default HookPoint<BorderFinish> finish() {
        return HookPoint.none();
    }

    /** The instance without any event. */
    @AnyThread
    static BorderHooks none() {
        return new BorderHooks() {};
    }
}
