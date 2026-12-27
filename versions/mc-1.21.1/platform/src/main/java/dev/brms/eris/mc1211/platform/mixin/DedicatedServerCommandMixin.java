// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.CommandMixinSupport;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.dedicated.DedicatedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code Commands#performPrefixedCommand} call of {@code
 * DedicatedServer#handleConsoleInputs} (console) and of the task {@code DedicatedServer#runCommand}
 * runs on the server thread (RCON). Reason (ADR-067): Paper's {@code ServerCommandEvent} and {@code
 * RemoteServerCommandEvent}, which NeoForge has no event for before the command is parsed.
 */
@Mixin(value = DedicatedServer.class, priority = ProtectionMixinPriority.VALUE)
abstract class DedicatedServerCommandMixin {

    private static final String PERFORM =
            "Lnet/minecraft/commands/Commands;performPrefixedCommand("
                    + "Lnet/minecraft/commands/CommandSourceStack;Ljava/lang/String;)V";

    @WrapWithCondition(
            method = "handleConsoleInputs()V",
            at = @At(value = "INVOKE", target = PERFORM),
            require = 1)
    private boolean eris$consoleCommand(
            Commands commands, CommandSourceStack source, String command) {
        CommandMixinSupport.Server handler = CommandMixinSupport.server();
        return handler == null || handler.runsServer(commands, source, command, false);
    }

    /** The lambda of {@code runCommand}, the same name in the compiled and the shipped server. */
    @WrapWithCondition(
            method = "lambda$runCommand$3(Ljava/lang/String;)V",
            at = @At(value = "INVOKE", target = PERFORM),
            require = 1)
    private boolean eris$remoteCommand(
            Commands commands, CommandSourceStack source, String command) {
        CommandMixinSupport.Server handler = CommandMixinSupport.server();
        return handler == null || handler.runsServer(commands, source, command, false);
    }
}
