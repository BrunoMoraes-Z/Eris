// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.PlayerCommand;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.SignMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/**
 * Fires {@code player.command} for a command of a clicked sign (ADR-071). The game runs the answer
 * with the sign's own command source. Nothing here logs a command text.
 */
final class SignCommands implements SignMixinSupport.Click {

    private final ErisGameBridge bridge;
    private final SimpleHookPoint<PlayerCommand> hook;
    private final System.Logger logger;
    private boolean failureLogged;

    SignCommands(ErisGameBridge bridge, SimpleHookPoint<PlayerCommand> hook, System.Logger logger) {
        this.bridge = bridge;
        this.hook = hook;
        this.logger = logger;
    }

    @Override
    public String command(
            ServerPlayer player, Level level, BlockPos pos, boolean front, String command) {
        try {
            PlayerCommand event =
                    new PlayerCommand(
                            bridge.wrap(player),
                            command.startsWith("/") ? command : "/" + command,
                            new BlockRef(
                                    level.dimension().location().toString(),
                                    new BlockCoord(pos.getX(), pos.getY(), pos.getZ())),
                            front);
            hook.fire(event);
            if (event.cancelled()) {
                return null;
            }
            return event.edited() ? event.message() : command;
        } catch (Throwable t) {
            // Fail open, with the class only.
            if (!failureLogged) {
                failureLogged = true;
                logger.log(
                        System.Logger.Level.ERROR,
                        "The sign command hook failed; the command runs as written: "
                                + t.getClass().getName());
            }
            return command;
        }
    }
}
