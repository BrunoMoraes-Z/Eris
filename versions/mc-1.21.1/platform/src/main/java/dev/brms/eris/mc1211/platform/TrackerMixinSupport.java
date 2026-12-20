// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * Entry of the entity-tracker Mixin into the bridge (ADR-022). The handler is null unless a plugin
 * hid a player from another, so a server without vanish plugins pays one volatile read per tracker
 * update and the Mixin returns.
 */
public final class TrackerMixinSupport {

    /** What the Mixin calls; implemented by the bridge's visibility table. */
    public interface Handler {
        /** Whether {@code viewer} must not be paired with {@code entity}. */
        boolean hidden(ServerPlayer viewer, Entity entity);
    }

    private static volatile Handler handler;

    private TrackerMixinSupport() {}

    /** The current handler, or null when nobody is hidden. */
    public static Handler handler() {
        return handler;
    }

    /** Installs or clears the handler. */
    public static void handler(Handler value) {
        handler = value;
    }
}
