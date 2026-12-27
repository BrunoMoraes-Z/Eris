// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Hook points of portals (ADR-064), reached through {@link WorldHooks#portals()}. Both fire on the
 * main thread, before anything moves or is built. The payloads are not {@link Vetoable}. Each is
 * subscribed only while a plugin listens to a matching Bukkit event.
 */
public interface PortalHooks {

    /** A real player or an entity is about to travel through a nether, End or mod portal. */
    @AnyThread
    default HookPoint<PortalTravel> travel() {
        return HookPoint.none();
    }

    /** The game is about to build a portal or the End platform. */
    @AnyThread
    default HookPoint<PortalCreate> create() {
        return HookPoint.none();
    }

    /** The instance without any event. */
    @AnyThread
    static PortalHooks none() {
        return new PortalHooks() {};
    }
}
