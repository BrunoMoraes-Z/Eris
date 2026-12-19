// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import dev.brms.eris.mc1211.platform.command.CommandNodes;
import dev.brms.eris.plugin.LoadedPlugin;
import java.util.List;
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
                        .then(Commands.literal("plugins").executes(ErisCommand::plugins))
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

    private static int plugins(CommandContext<CommandSourceStack> context) {
        List<LoadedPlugin> plugins = PluginService.plugins();
        if (plugins.isEmpty()) {
            context.getSource().sendSuccess(() -> Component.literal("No plugins loaded"), false);
            return 0;
        }
        context.getSource()
                .sendSuccess(() -> Component.literal("Plugins (" + plugins.size() + "):"), false);
        for (LoadedPlugin plugin : plugins) {
            String line =
                    "- "
                            + plugin.name()
                            + " "
                            + plugin.descriptor().version()
                            + " ["
                            + plugin.state()
                            + "]"
                            + (plugin.failure().isEmpty() ? "" : " " + plugin.failure());
            context.getSource().sendSuccess(() -> Component.literal(line), false);
        }
        return plugins.size();
    }

    private static String commandNodes(net.minecraft.server.MinecraftServer server) {
        var census = CommandNodes.census(server, false);
        return census == null ? "stock dispatcher" : CommandNodes.describe(census);
    }

    private static int status(CommandContext<CommandSourceStack> context) {
        String text =
                "Eris platform | plugins active: "
                        + PlatformHooks.pluginsActive()
                        + " | "
                        + MixinAudit.describe()
                        + " | command nodes: "
                        + commandNodes(context.getSource().getServer());
        context.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }
}
