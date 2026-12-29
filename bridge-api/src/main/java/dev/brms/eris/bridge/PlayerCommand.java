// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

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
    private final BlockRef sign;
    private final boolean signFront;
    private boolean cancelled;

    /**
     * @param message the command with its leading slash
     */
    public PlayerCommand(PlayerBridge player, String message) {
        this(player, message, null, false);
    }

    /**
     * A command of a clicked sign (ADR-071; Bukkit {@code PlayerSignCommandPreprocessEvent}).
     *
     * @param sign the sign, {@code null} for a typed command
     * @param signFront whether the front was clicked
     */
    public PlayerCommand(PlayerBridge player, String message, BlockRef sign, boolean signFront) {
        this.sign = sign;
        this.signFront = signFront;
        this.player = player;
        this.original = Objects.requireNonNull(message, "message");
        this.message = message;
    }

    public PlayerBridge player() {
        return player;
    }

    /** The sign the command comes from, empty for a typed command. */
    public Optional<BlockRef> sign() {
        return Optional.ofNullable(sign);
    }

    /** The side of {@link #sign()} that was clicked. */
    public boolean signFront() {
        return signFront;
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
