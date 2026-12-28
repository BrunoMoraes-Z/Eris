// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Hook points of the server (ADR-070), reached through {@link ServerInfoBridge#hooks()}. All fire
 * on the main thread.
 */
public interface ServerHooks {

    /** A tick starts. */
    @AnyThread
    default HookPoint<TickStart> tickStart() {
        return HookPoint.none();
    }

    /** A tick ended. */
    @AnyThread
    default HookPoint<TickEnd> tickEnd() {
        return HookPoint.none();
    }

    /** A resource reload finished. */
    @AnyThread
    default HookPoint<Reloaded> reloaded() {
        return HookPoint.none();
    }

    /** The whitelist is about to be switched on or off. */
    @AnyThread
    default HookPoint<WhitelistToggle> whitelistToggle() {
        return HookPoint.none();
    }

    /** A profile is about to be added to or removed from the whitelist. */
    @AnyThread
    default HookPoint<WhitelistEntry> whitelistEntry() {
        return HookPoint.none();
    }

    /** A login is being checked against the whitelist. */
    @AnyThread
    default HookPoint<WhitelistCheck> whitelistCheck() {
        return HookPoint.none();
    }

    /** The instance without any event. */
    @AnyThread
    static ServerHooks none() {
        return new ServerHooks() {};
    }
}
