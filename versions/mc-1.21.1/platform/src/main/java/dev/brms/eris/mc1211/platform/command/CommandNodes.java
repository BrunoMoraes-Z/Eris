// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.command;

import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Lifecycle glue of the command nodes (ADR-014, Amendment A.8): resync of the origin registry and
 * the census of nodes that are not Eris nodes.
 */
public final class CommandNodes {

    private static final Logger LOGGER = LoggerFactory.getLogger("eris");

    private CommandNodes() {}

    /** {@code RegisterCommandsEvent} at LOWEST: every mod has registered; pick up late changes. */
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        CommandNode<CommandSourceStack> root = event.getDispatcher().getRoot();
        if (root instanceof ErisRootNode eris) {
            eris.origins().sync();
        }
    }

    /** {@code ServerStartedEvent}: last sync point, then the census at DEBUG level. */
    public static void onServerStarted(ServerStartedEvent event) {
        OriginRegistry.Census census = census(event.getServer(), true);
        if (census != null && LOGGER.isDebugEnabled()) {
            LOGGER.debug("Command nodes: {}", describe(census));
        }
    }

    /** The census of the live dispatcher, or {@code null} when it is not an Eris dispatcher. */
    public static OriginRegistry.Census census(MinecraftServer server, boolean sync) {
        if (server.getCommands().getDispatcher().getRoot() instanceof ErisRootNode root) {
            if (sync) {
                root.origins().sync();
            }
            return root.origins().census();
        }
        return null;
    }

    /** One-line description for {@code /eris status} and the DEBUG log. */
    public static String describe(OriginRegistry.Census census) {
        return census.erisNodes()
                + " of "
                + census.nodes()
                + " nodes are Eris nodes, non-Eris by class "
                + census.foreignByClass()
                + ", kept stock redirects "
                + census.keptRedirects()
                + ", desyncs "
                + census.desyncs();
    }
}
