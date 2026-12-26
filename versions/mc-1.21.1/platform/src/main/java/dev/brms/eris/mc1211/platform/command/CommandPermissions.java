// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.command;

import dev.brms.eris.bridge.Tri;
import dev.brms.eris.mc1211.platform.bridge.PermissionService;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The provider layer of {@code canUse} (ADR-014, Amendment A.3 and A.8). Its methods are free of
 * allocation: with no mod or plugin provider {@link #active} and {@link #paperDefaults} are a few
 * volatile reads and the stock requirement decides.
 */
final class CommandPermissions {

    private static final Logger LOGGER = LoggerFactory.getLogger("eris");
    private static final AtomicBoolean REPORTED = new AtomicBoolean();

    private CommandPermissions() {}

    /** Whether any mod or plugin permission provider exists. */
    static boolean active() {
        return PermissionService.commandProviders();
    }

    /** Whether vanilla commands follow Paper's defaults (ADR-014, Amendment F.4). */
    static boolean paperDefaults() {
        return PermissionService.paperDefaults();
    }

    /**
     * The decision for {@code node}: {@code 1} grants, {@code 0} denies, {@code -1} defers to the
     * node's own requirement (non-player source, a fake player, no opinion, or a failure).
     */
    static int decide(String node, CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            return -1; // console, RCON, command block, function: stock requirement
        }
        if (player instanceof FakePlayer) {
            return -1; // a mod machine has no rights of its UUID's owner (ADR-040)
        }
        try {
            Tri answer = PermissionService.commandAnswer(player.getUUID(), node);
            if (answer == Tri.TRUE) {
                return 1;
            }
            return answer == Tri.FALSE ? 0 : -1;
        } catch (RuntimeException | LinkageError t) {
            if (REPORTED.compareAndSet(false, true)) {
                LOGGER.debug(
                        "A permission provider failed while deciding command node {}; the"
                                + " command's own requirement is used (reported once)",
                        node,
                        t);
            }
            return -1; // a provider problem never reaches Brigadier
        }
    }
}
