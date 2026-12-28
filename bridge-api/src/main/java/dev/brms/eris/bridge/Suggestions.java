// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Completions are about to be sent to a player (ADR-070). The entries and the range they replace,
 * {@link #start()} and {@link #length()}, can be changed.
 *
 * <p>There is no "edited" flag: the platform compares with its own copy, and the binding writes
 * back only what the plugin changed, never a tooltip that only went from JSON to a component and
 * back.
 */
public final class Suggestions {

    /** One completion; {@code tooltipJson} is component JSON, {@code null} for none. */
    public record Entry(String text, String tooltipJson) {
        public Entry {
            Objects.requireNonNull(text, "text");
        }
    }

    private final PlayerBridge player;
    private final String line;
    private int start;
    private int length;
    private final List<Entry> entries;
    private boolean cancelled;

    public Suggestions(
            PlayerBridge player, String line, int start, int length, List<Entry> entries) {
        this.player = Objects.requireNonNull(player, "player");
        this.line = Objects.requireNonNull(line, "line");
        this.start = start;
        this.length = length;
        this.entries = new ArrayList<>(entries);
    }

    public PlayerBridge player() {
        return player;
    }

    public String line() {
        return line;
    }

    public int start() {
        return start;
    }

    public int length() {
        return length;
    }

    /**
     * Changes the part of the line the entries replace.
     *
     * @throws IllegalArgumentException if either is negative or the end is past the line
     */
    public void range(int start, int length) {
        if (start < 0 || length < 0 || length > line.length() - start) {
            throw new IllegalArgumentException(
                    "range " + start + "+" + length + " outside a line of " + line.length());
        }
        this.start = start;
        this.length = length;
    }

    /** The completions; writable through the list itself. */
    public List<Entry> entries() {
        return entries;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
