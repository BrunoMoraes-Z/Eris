// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.SenderKind;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.rcon.RconConsoleSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.MinecartCommandBlock;
import net.minecraft.world.level.BaseCommandBlock;

/** The sender-to-source mapping of ADR-034 decision 3. */
final class SenderSources {

    private SenderSources() {}

    /** What a command source is, for the senders the platform wraps around a stack. */
    static SenderKind kindOf(CommandSourceStack source) {
        CommandSource origin = source.source;
        // A non-player entity that runs the command (`/execute as`, a command minecart's own
        // entity aside) is the sender, as on Paper (ADR-034 Amendment A).
        Entity executor = source.getEntity();
        if (executor != null
                && !(executor instanceof ServerPlayer)
                && !(executor instanceof MinecartCommandBlock)) {
            return SenderKind.ENTITY;
        }
        if (origin instanceof RconConsoleSource) {
            return SenderKind.RCON;
        }
        if (origin instanceof BaseCommandBlock) {
            return source.getEntity() instanceof MinecartCommandBlock
                    ? SenderKind.COMMAND_BLOCK_MINECART
                    : SenderKind.COMMAND_BLOCK;
        }
        return SenderKind.OTHER;
    }

    /**
     * The source a sender runs commands as. Decided by what the sender is, never by what {@code
     * kind()} claims: only platform senders map.
     *
     * @throws IllegalArgumentException for any other sender, and for a mapped one that cannot run
     */
    static CommandSourceStack stackOf(CommandSenderBridge sender) {
        if (sender instanceof StackSender mapped) {
            return mapped.commandSource();
        }
        throw new IllegalArgumentException("Unsupported sender: " + sender.name());
    }
}
