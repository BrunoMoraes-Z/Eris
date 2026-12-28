// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Objects;

/**
 * A player's client asked for the completions of a line, before the game looks at it (Paper's
 * {@code AsyncTabCompleteEvent}). It fires for every such request, commands of the game and of mods
 * included, and <b>not</b> on the main thread: handlers may block and must not touch game state.
 *
 * <p>After the handlers return, the platform does what Paper does with the outcome:
 *
 * <ul>
 *   <li>{@link #cancelled()}: nothing is sent;
 *   <li>else {@link #handled()}: the game is not asked; {@link #completions()} are sent, and
 *       nothing is sent when the list is empty;
 *   <li>otherwise the request goes to the game on the main thread, as without plugins.
 * </ul>
 *
 * <p>The instance is confined to the thread that fires the hook. The line may carry a password:
 * never log it.
 */
public final class PlayerTabComplete {

    /**
     * One answer. It replaces the text after the last space of the line.
     *
     * @param text the completion; one that reads as an {@code int} is sorted as a number, as Paper
     *     does
     * @param tooltipJson a Minecraft JSON text component, or null for none
     */
    public record Completion(String text, String tooltipJson) {
        public Completion {
            Objects.requireNonNull(text, "text");
        }
    }

    private final PlayerBridge player;
    private final String buffer;
    private List<Completion> completions = List.of();
    private boolean handled;
    private boolean cancelled;

    public PlayerTabComplete(PlayerBridge player, String buffer) {
        this.player = Objects.requireNonNull(player, "player");
        this.buffer = Objects.requireNonNull(buffer, "buffer");
    }

    public PlayerBridge player() {
        return player;
    }

    /** The line up to the cursor as the client sent it, a command's leading slash included. */
    public String buffer() {
        return buffer;
    }

    /** Never null. */
    public List<Completion> completions() {
        return completions;
    }

    public void completions(List<Completion> completions) {
        this.completions = List.copyOf(completions);
    }

    public boolean handled() {
        return handled;
    }

    public void handled(boolean handled) {
        this.handled = handled;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
