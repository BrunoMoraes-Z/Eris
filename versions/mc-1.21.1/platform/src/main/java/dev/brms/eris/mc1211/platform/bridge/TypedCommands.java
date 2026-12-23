// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.brigadier.ParseResults;
import dev.brms.eris.bridge.PlayerCommand;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.CommandMixinSupport;
import java.util.Map;
import java.util.function.BooleanSupplier;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSigningContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.SignableCommand;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.FutureChain;

/**
 * Fires {@code player.command} for a typed command and runs the replacement a plugin asked for
 * (ADR-039 section 6), as Paper's two command packet paths do. Nothing here logs a command text.
 */
final class TypedCommands implements CommandMixinSupport.Typed {

    private final ErisGameBridge bridge;
    private final SimpleHookPoint<PlayerCommand> hook;
    private final System.Logger logger;
    private boolean failureLogged;

    /** Whether unsigned commands with signable arguments are refused; a field for the tests. */
    BooleanSupplier secureProfiles;

    TypedCommands(
            ErisGameBridge bridge, SimpleHookPoint<PlayerCommand> hook, System.Logger logger) {
        this.bridge = bridge;
        this.hook = hook;
        this.logger = logger;
        this.secureProfiles = () -> bridge.server().enforceSecureProfile();
    }

    @Override
    public boolean runsTyped(ServerPlayer player, String command, FutureChain chain) {
        PlayerCommand event;
        try {
            event = new PlayerCommand(bridge.wrap(player), "/" + command);
            hook.fire(event);
        } catch (Throwable t) {
            // Before any decision: fail open, with the class only.
            if (!failureLogged) {
                failureLogged = true;
                logger.log(
                        System.Logger.Level.ERROR,
                        "The player.command hook failed; the command runs as typed: "
                                + t.getClass().getName());
            }
            return true;
        }
        // From here on a plugin decided: the typed command must not run instead.
        if (event.cancelled()) {
            return false;
        }
        String message = event.message();
        // Paper drops the first character, whatever it is.
        String replacement = message.isEmpty() ? "" : message.substring(1);
        if (replacement.equals(command)) {
            return true;
        }
        run(player, replacement, chain);
        return false;
    }

    /** The replacement, without signatures: they sign the typed text. */
    private void run(ServerPlayer player, String command, FutureChain chain) {
        Commands commands = bridge.server().getCommands();
        ParseResults<CommandSourceStack> parsed =
                commands.getDispatcher().parse(command, player.createCommandSourceStack());
        if (chain == null) {
            if (secureProfiles.getAsBoolean() && SignableCommand.hasSignableArguments(parsed)) {
                // The game's refusal; its log line would print the command, so there is none.
                player.sendSystemMessage(
                        Component.translatable("chat.disabled.invalid_command_signature")
                                .withStyle(ChatFormatting.RED));
                return;
            }
        } else {
            CommandSigningContext unsigned = new CommandSigningContext.SignedArguments(Map.of());
            parsed =
                    Commands.mapSource(
                            parsed, source -> source.withSigningContext(unsigned, chain));
        }
        commands.performCommand(parsed, command);
    }
}
