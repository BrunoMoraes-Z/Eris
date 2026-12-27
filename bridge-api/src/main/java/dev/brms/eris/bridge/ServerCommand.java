// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * The console, RCON or a command block is about to run a command (ADR-067; Bukkit {@code
 * ServerCommandEvent}, and {@code RemoteServerCommandEvent} when the sender's kind is {@link
 * SenderKind#RCON}). It fires before the command is parsed and before NeoForge's {@code
 * CommandEvent}. Commands of players ({@link PlayerCommand}), plugins, functions and mods do not
 * fire it. The text may carry a password: never log it.
 *
 * <p>A cancel runs nothing. A cancelled command block counts as run without success.
 *
 * <p>Not {@link Vetoable}: mods decide later, in {@code CommandEvent}, and their cancel stands.
 * Main-thread confined: a handler must not retain the instance.
 */
public final class ServerCommand {

    private final CommandSenderBridge sender;
    private String command;
    private boolean cancelled;

    /**
     * @param command the text as it was typed or received; a command block's has lost one leading
     *     slash, as on Paper
     */
    public ServerCommand(CommandSenderBridge sender, String command) {
        this.sender = Objects.requireNonNull(sender, "sender");
        this.command = Objects.requireNonNull(command, "command");
    }

    /** Who runs it; its {@link CommandSenderBridge#kind()} says where the command came from. */
    public CommandSenderBridge sender() {
        return sender;
    }

    /** The command to run, with or without a leading slash. */
    public String command() {
        return command;
    }

    /** Replaces the command to run; the sender stays the same. */
    public void command(String command) {
        this.command = Objects.requireNonNull(command, "command");
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
