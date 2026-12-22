// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player typed a command, fired on the main thread before the command runs and before NeoForge's
 * {@code CommandEvent} (ADR-039; Bukkit {@code PlayerCommandPreprocessEvent}). It fires for the
 * player's own command packets only, never for commands run by plugins, functions, command blocks,
 * the console or mods. The payload has a command text that may carry a password: never log it.
 *
 * <p>A cancel runs nothing. A changed {@link #message()} runs instead of the typed command, without
 * the client's signatures, because they sign the typed text.
 *
 * <p>Not {@link Vetoable}: mods decide later, in {@code CommandEvent}, and their cancel stands.
 * Main-thread confined: a handler must not retain the instance.
 */
public final class PlayerCommand {

    private final PlayerBridge player;
    private final String original;
    private String message;
    private boolean cancelled;

    /**
     * @param message the command with its leading slash
     */
    public PlayerCommand(PlayerBridge player, String message) {
        this.player = player;
        this.original = Objects.requireNonNull(message, "message");
        this.message = message;
    }

    public PlayerBridge player() {
        return player;
    }

    /** The command to run, with its leading slash. */
    public String message() {
        return message;
    }

    /** Replaces the command to run; the text keeps its leading slash. */
    public void message(String message) {
        this.message = Objects.requireNonNull(message, "message");
    }

    /** Whether the command to run differs from the typed one. */
    public boolean edited() {
        return !original.equals(message);
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
