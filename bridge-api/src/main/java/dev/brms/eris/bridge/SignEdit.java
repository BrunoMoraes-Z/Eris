// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;

/**
 * A player finished editing a sign, fired on the main thread before the text is stored. {@code
 * lines} are the four lines the client sent as plain text. A plugin may replace them with {@link
 * #linesJson(List)}, four text components in the game's JSON text form (as {@code PlayerKick}'s
 * reason is), so colours and styles survive; cancelling leaves the sign as it was and tells the
 * client to redraw it. Real players only.
 */
public final class SignEdit {

    private final PlayerBridge player;
    private final String worldKey;
    private final int x;
    private final int y;
    private final int z;
    private final boolean front;
    private final List<String> lines;
    private List<String> linesJson;
    private boolean cancelled;

    public SignEdit(
            PlayerBridge player,
            String worldKey,
            int x,
            int y,
            int z,
            boolean front,
            List<String> lines) {
        this.player = player;
        this.worldKey = worldKey;
        this.x = x;
        this.y = y;
        this.z = z;
        this.front = front;
        this.lines = List.copyOf(lines);
    }

    public PlayerBridge player() {
        return player;
    }

    public String worldKey() {
        return worldKey;
    }

    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int z() {
        return z;
    }

    /** Whether the front side is edited. */
    public boolean front() {
        return front;
    }

    /** The four plain lines the client sent. */
    public List<String> lines() {
        return lines;
    }

    /** The replacement lines as JSON text components, or {@code null} when unchanged. */
    public List<String> linesJson() {
        return linesJson;
    }

    public void linesJson(List<String> linesJson) {
        if (linesJson != null && linesJson.size() != 4) {
            throw new IllegalArgumentException("A sign has four lines, got " + linesJson.size());
        }
        this.linesJson = linesJson == null ? null : List.copyOf(linesJson);
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
