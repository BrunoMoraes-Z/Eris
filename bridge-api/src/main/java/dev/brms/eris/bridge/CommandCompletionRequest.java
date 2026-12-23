// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * One request to complete the arguments of a plugin command (ADR-041).
 *
 * @param label the name or alias typed, without the slash, as {@link CommandHandler#execute} gets
 *     it
 * @param arguments everything typed after the label and its space, up to the cursor; may be empty
 * @param buffer the whole line up to the cursor, as the sender's side sent it: a player's line
 *     starts with a slash. It ends with {@code arguments}
 * @param position where the command source stands: the player's position, the world spawn for the
 *     console
 */
public record CommandCompletionRequest(
        String label, String arguments, String buffer, LocationRecord position) {

    public CommandCompletionRequest {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(arguments, "arguments");
        Objects.requireNonNull(buffer, "buffer");
        Objects.requireNonNull(position, "position");
        if (!buffer.endsWith(arguments)) {
            throw new IllegalArgumentException("buffer does not end with the arguments");
        }
    }

    /**
     * The arguments as Bukkit splits them, in a new array: one element per single space, empty ones
     * kept, so the last element is the word being typed and there is always at least one element.
     */
    public String[] args() {
        return arguments.split(" ", -1);
    }

    /** The index in {@link #buffer} of the word being typed; completions replace the text there. */
    public int replaceFrom() {
        return buffer.lastIndexOf(' ') + 1;
    }
}
