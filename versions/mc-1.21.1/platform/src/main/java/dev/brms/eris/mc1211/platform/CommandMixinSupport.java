// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.FutureChain;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Entry of the command Mixins into the bridge: typed commands (ADR-039 section 6) and those of the
 * console, RCON and command blocks (ADR-067). Each switch is one volatile handler field, null
 * unless a plugin listens. A command text may hold a password: nothing here logs it.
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

    /** The console, RCON or a command block, just before the game runs its command (ADR-067). */
    public interface Server {
        /**
         * Whether the game should go on and run {@code command} as it is. False when a plugin
         * cancelled it, or replaced it: the handler has then run the replacement itself.
         *
         * @param command the text as the game holds it, a command block's with its slash
         * @param commandBlock whether a command block or command minecart runs it
         */
        boolean runsServer(
                Commands commands, CommandSourceStack source, String command, boolean commandBlock);
    }

    /** A command line that did not parse, just before the game says so (ADR-070). */
    public interface Unknown {
        /**
         * Whether the game should send its own two messages. False when a plugin changed or removed
         * them: the handler has then sent the replacement itself.
         *
         * @param line the command as the game parsed it, without a slash
         * @param error the game's first message
         */
        boolean keepsGameMessage(
                CommandSourceStack source,
                String line,
                Component error,
                CommandSyntaxException failure);
    }

    private static volatile Typed typed;
    private static volatile Server server;
    private static volatile Unknown unknown;
    // Server thread: the failure whose context line must not follow the replaced message. Compared
    // by identity between the two sends of one finishParsing call, so nothing is allocated for it.
    private static CommandSyntaxException silenced;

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

    /** Null unless a plugin listens. */
    public static Server server() {
        return server;
    }

    public static void setServer(Server handler) {
        server = handler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switch stays. */
    public static void clearServer(Server handler) {
        if (server == handler) {
            server = null;
        }
    }

    /** Null unless a plugin listens. */
    public static Unknown unknown() {
        return unknown;
    }

    public static void setUnknown(Unknown handler) {
        unknown = handler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switch stays. */
    public static void clearUnknown(Unknown handler) {
        if (unknown == handler) {
            unknown = null;
        }
    }

    /** The game's second message, the context line, of {@code failure} is not to be sent. */
    public static void silence(CommandSyntaxException failure) {
        silenced = failure;
    }

    /** Whether the context line of {@code failure} still goes out. */
    public static boolean keepsContext(CommandSyntaxException failure) {
        if (silenced != failure) {
            return true;
        }
        silenced = null;
        return false;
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
