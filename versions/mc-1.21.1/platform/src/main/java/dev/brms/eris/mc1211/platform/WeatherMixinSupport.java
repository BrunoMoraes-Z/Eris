// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.bridge.WeatherChange;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.ServerLevelData;

/**
 * Entry of the weather Mixin into the bridge (ADR-050). The switch is one volatile handler field,
 * null unless a plugin listens, so a server without such plugins pays one volatile read.
 */
public final class WeatherMixinSupport {

    /** What the Mixin calls; implemented by the bridge's world hooks. */
    public interface Handler {
        /**
         * The game is about to write {@code state} into {@code data}. Returns false when a plugin
         * refused the change. Never throws.
         */
        boolean allows(
                ServerLevel level,
                ServerLevelData data,
                WeatherChange.Kind kind,
                boolean state,
                WeatherChange.Cause cause);
    }

    private static volatile Handler handler;

    private WeatherMixinSupport() {}

    public static Handler handler() {
        return handler;
    }

    public static void set(Handler next) {
        handler = next;
    }

    /** Switches off what {@code held} still holds; a newer handler stays. */
    public static void clear(Handler held) {
        if (handler == held) {
            handler = null;
        }
    }
}
