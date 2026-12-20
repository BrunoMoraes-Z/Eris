// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Optional;

/**
 * A player finished editing a sign, fired on the main thread before the text is stored. {@code
 * lines} are the four lines the client sent as plain text. A plugin may replace them with {@link
 * #linesJson(List)}, four text components in the game's JSON text form (as {@code PlayerKick}'s
 * reason is), so colours and styles survive; cancelling leaves the sign as it was and tells the
 * client to redraw it. Real players only.
 *
 * <p>Main-thread confined: a handler must not retain the instance.
 */
public final class SignEdit implements Vetoable {

    private final PlayerBridge player;
    private final String worldKey;
    private final BlockCoord position;
    private final boolean front;
    private final List<String> lines;
    private List<String> linesJson;
    private final boolean vetoed;
    private boolean cancelled;

    /**
     * Creates the payload for an event a mod cancelled when {@code vetoed} is true (ADR-028). A
     * vetoed payload starts cancelled; the platform discards whatever the plugins do to it.
     */
    public SignEdit(
            PlayerBridge player,
            String worldKey,
            BlockCoord position,
            boolean front,
            List<String> lines,
            boolean vetoed) {
        if (lines.size() != 4) {
            throw new IllegalArgumentException("A sign has four lines, got " + lines.size());
        }
        this.player = player;
        this.worldKey = worldKey;
        this.position = position;
        this.front = front;
        this.lines = List.copyOf(lines);
        this.vetoed = vetoed;
        this.cancelled = vetoed;
    }

    /** Creates the payload for an event no mod cancelled ({@code vetoed = false}). */
    public SignEdit(
            PlayerBridge player,
            String worldKey,
            BlockCoord position,
            boolean front,
            List<String> lines) {
        this(player, worldKey, position, front, lines, false);
    }

    public PlayerBridge player() {
        return player;
    }

    public String worldKey() {
        return worldKey;
    }

    public BlockCoord position() {
        return position;
    }

    /** Whether the front side is edited. */
    public boolean front() {
        return front;
    }

    /** The four plain lines the client sent. */
    public List<String> lines() {
        return lines;
    }

    /** The replacement lines as JSON text components; empty when the plugin left them alone. */
    public Optional<List<String>> linesJson() {
        return Optional.ofNullable(linesJson);
    }

    public void linesJson(List<String> linesJson) {
        if (linesJson.size() != 4) {
            throw new IllegalArgumentException("A sign has four lines, got " + linesJson.size());
        }
        this.linesJson = List.copyOf(linesJson);
    }

    /**
     * Whether a mod cancelled the NeoForge event before the bridge ran (ADR-028). When true the
     * game action stays cancelled whatever a plugin writes to this payload: the platform applies
     * nothing. Set at construction, so it is safe to read from the main thread only like the rest
     * of the payload.
     */
    @Override
    public boolean vetoed() {
        return vetoed;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
