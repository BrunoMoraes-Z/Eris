// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Completions are about to be sent to a player (ADR-070). Only the entries can be changed; {@link
 * #start()} and {@link #length()} say which part of the line they replace.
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
    private final int start;
    private final int length;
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
