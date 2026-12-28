// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

/**
 * Entry of the client-settings and completion Mixins into the bridge. Each switch is one volatile
 * handler field, null unless a plugin listens. A handler never throws.
 */
public final class ClientPacketMixinSupport {

    /** A player in the world is about to get another client language. Server thread. */
    public interface Locales {
        void changing(ServerPlayer player, String locale);
    }

    /** A player asked for completions. Network thread. */
    public interface Completions {
        /**
         * @return true when the bridge takes the request over and the game must not handle it now
         */
        boolean intercept(
                ServerGamePacketListenerImpl listener,
                ServerPlayer player,
                ServerboundCommandSuggestionPacket packet);
    }

    private static volatile Locales locales;
    private static volatile Completions completions;

    private ClientPacketMixinSupport() {}

    public static Locales locales() {
        return locales;
    }

    public static Completions completions() {
        return completions;
    }

    public static synchronized void set(Locales handler) {
        locales = handler;
    }

    public static synchronized void set(Completions handler) {
        completions = handler;
    }

    public static synchronized void clear(Locales handler) {
        if (locales == handler) {
            locales = null;
        }
    }

    public static synchronized void clear(Completions handler) {
        if (completions == handler) {
            completions = null;
        }
    }
}
