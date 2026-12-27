// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Entry of the login place of {@code PlayerList#placeNewPlayer} into the bridge (ADR-067, {@code
 * PlayerSpawnLocationEvent}). The handler is null unless a plugin listens, and never throws.
 */
public final class LoginPlaceMixinSupport {

    /** Where a player who logs in is placed. */
    public interface Place {
        /**
         * @param level the world the game chose, which {@code player} already has
         * @return the world to join; when it is another one, the player was moved into it
         */
        ServerLevel place(ServerPlayer player, ServerLevel level);
    }

    private static volatile Place place;

    private LoginPlaceMixinSupport() {}

    public static Place place() {
        return place;
    }

    public static void set(Place handler) {
        place = handler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switch stays. */
    public static void clear(Object handler) {
        if (place == handler) {
            place = null;
        }
    }
}
