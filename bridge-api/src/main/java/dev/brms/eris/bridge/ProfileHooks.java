// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Hook points of profile lookups (ADR-070), reached through {@link ProfileBridge#hooks()}. Both
 * fire <b>on the thread that makes the lookup</b>, the server thread or any other (ADR-009
 * Amendment H): a payload is confined to that thread and holds only values.
 */
public interface ProfileHooks {

    /** A name is looked up; fired before and after. */
    @AnyThread
    default HookPoint<ProfileLookup> lookup() {
        return HookPoint.none();
    }

    /** A profile is filled with its properties; fired before and after. */
    @AnyThread
    default HookPoint<ProfileFill> fill() {
        return HookPoint.none();
    }

    /** The instance without any event. */
    @AnyThread
    static ProfileHooks none() {
        return new ProfileHooks() {};
    }
}
