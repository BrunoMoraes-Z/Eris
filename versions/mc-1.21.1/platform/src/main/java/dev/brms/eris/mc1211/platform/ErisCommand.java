// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/** The {@code /eris} command tree. */
final class ErisCommand {

    private ErisCommand() {}

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("eris")
                        .then(Commands.literal("version").executes(ErisCommand::version))
                        .then(
                                Commands.literal("status")
                                        .requires(source -> source.hasPermission(2))
                                        .executes(ErisCommand::status)));
    }

    private static int version(CommandContext<CommandSourceStack> context) {
        String text = PlatformVersions.detect().describe();
        context.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> context) {
        String text =
                "Eris platform | plugins active: "
                        + PlatformHooks.pluginsActive()
                        + " | "
                        + MixinAudit.describe();
        context.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }
}
