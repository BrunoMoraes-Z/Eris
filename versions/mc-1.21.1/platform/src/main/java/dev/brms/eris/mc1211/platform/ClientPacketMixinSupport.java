// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.brigadier.suggestion.Suggestions;
import java.util.function.Consumer;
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

    /** The game is about to send completions to a player (ADR-070). */
    public interface Offers {
        /**
         * The consumer to use in place of {@code send}. It asks the plugins, on the server thread,
         * and passes on to {@code send} what they leave.
         */
        Consumer<Suggestions> offering(
                ServerPlayer player, String line, Consumer<Suggestions> send);
    }

    private static volatile Offers offers;
    private static volatile Locales locales;
    private static volatile Completions completions;

    private ClientPacketMixinSupport() {}

    public static Offers offers() {
        return offers;
    }

    public static synchronized void setOffers(Offers handler) {
        offers = handler;
    }

    public static synchronized void clearOffers(Offers handler) {
        if (offers == handler) {
            offers = null;
        }
    }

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
