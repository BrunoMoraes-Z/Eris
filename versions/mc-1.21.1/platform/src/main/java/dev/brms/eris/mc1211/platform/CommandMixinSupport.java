// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.FutureChain;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Entry of the typed-command Mixin into the bridge (ADR-039 section 6). The hook switch is one
 * volatile handler field, null unless a plugin listens. A command text may hold a password: nothing
 * here logs it.
 */
public final class CommandMixinSupport {

    /** A real player's command packet, just before the game runs it. */
    public interface Typed {
        /**
         * Whether the game should go on and run {@code command} as typed. When a plugin replaced
         * it, the handler has run the replacement itself and answers false.
         *
         * @param command the typed text, without the slash
         * @param chain the message chain of the signed path, null for the unsigned one
         */
        boolean runsTyped(ServerPlayer player, String command, FutureChain chain);
    }

    private static volatile Typed typed;

    private CommandMixinSupport() {}

    public static Typed typed() {
        return typed;
    }

    public static void set(Typed handler) {
        typed = handler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switch stays. */
    public static void clear(Typed handler) {
        if (typed == handler) {
            typed = null;
        }
    }

    /**
     * The slow path behind the Mixin's switch check. Real players on the server thread only
     * (ADR-016); any other caller keeps the game's behaviour.
     */
    public static boolean runsTyped(
            Typed handler, ServerPlayer player, String command, FutureChain chain) {
        if (player instanceof FakePlayer || !player.server.isSameThread()) {
            return true;
        }
        return handler.runsTyped(player, command, chain);
    }
}
