// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.command;

import dev.brms.eris.bridge.Tri;
import dev.brms.eris.mc1211.platform.bridge.PermissionService;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;

/**
 * The provider layer of {@code canUse} (ADR-014, Amendment A.3 and A.8). Both methods are free of
 * allocation: with no mod or plugin provider {@link #active} is a few volatile reads and the stock
 * requirement decides.
 */
final class CommandPermissions {

    private CommandPermissions() {}

    /** Whether any mod or plugin permission provider exists. */
    static boolean active() {
        return PermissionService.commandProviders();
    }

    /**
     * The decision for {@code node}: {@code 1} grants, {@code 0} denies, {@code -1} defers to the
     * node's own requirement (non-player source, no opinion, or a failure).
     */
    static int decide(String node, CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            return -1; // console, RCON, command block, function: stock requirement
        }
        try {
            Tri answer = PermissionService.commandAnswer(player.getUUID(), node);
            if (answer == Tri.TRUE) {
                return 1;
            }
            return answer == Tri.FALSE ? 0 : -1;
        } catch (RuntimeException | LinkageError t) {
            return -1; // a provider problem never reaches Brigadier
        }
    }
}
