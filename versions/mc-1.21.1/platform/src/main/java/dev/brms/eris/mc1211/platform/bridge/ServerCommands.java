// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ServerCommand;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.CommandMixinSupport;
import java.util.function.Function;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

/**
 * Fires {@code command.server} for the console, RCON and command blocks (ADR-067) and runs the
 * replacement a plugin asked for, with the same source, so a command block still counts its success
 * and {@code CommandEvent} sees the command that really runs, once. The Mixin switch is on only
 * while a plugin listens. Nothing here logs a command text.
 */
final class ServerCommands implements CommandMixinSupport.Server {

    private final Function<CommandSourceStack, CommandSenderBridge> senders;
    private final System.Logger logger;
    private final SimpleHookPoint<ServerCommand> hook;
    private final ActivatingHookPoint<ServerCommand> active;
    // Guarded by this.
    private boolean closed;
    private boolean failureLogged;

    ServerCommands(
            Function<CommandSourceStack, CommandSenderBridge> senders, System.Logger logger) {
        this.senders = senders;
        this.logger = logger;
        this.hook = new SimpleHookPoint<>("command.server", logger);
        this.active = new ActivatingHookPoint<>(hook, this::sync);
    }

    HookPoint<ServerCommand> hook() {
        return active;
    }

    private synchronized void sync() {
        if (!closed && hook.hasSubscribers()) {
            CommandMixinSupport.setServer(this);
        } else {
            CommandMixinSupport.clearServer(this);
        }
    }

    synchronized void close() {
        closed = true;
        CommandMixinSupport.clearServer(this);
    }

    @Override
    public boolean runsServer(
            Commands commands, CommandSourceStack source, String command, boolean commandBlock) {
        if (!source.getServer().isSameThread()) {
            return true;
        }
        // Paper drops one leading slash of a command block before the event, not of the others.
        String shown = commandBlock && command.startsWith("/") ? command.substring(1) : command;
        ServerCommand event;
        try {
            event = new ServerCommand(senders.apply(source), shown);
            hook.fire(event);
        } catch (Throwable t) {
            // Before any decision: fail open, with the class only.
            if (!failureLogged) {
                failureLogged = true;
                logger.log(
                        System.Logger.Level.ERROR,
                        "The command.server hook failed; the command runs unchanged: "
                                + t.getClass().getName());
            }
            return true;
        }
        if (event.cancelled()) {
            return false;
        }
        if (event.command().equals(shown)) {
            return true;
        }
        // Outside the try: what the game does with a failing command stays the game's.
        commands.performPrefixedCommand(source, event.command());
        return false;
    }
}
