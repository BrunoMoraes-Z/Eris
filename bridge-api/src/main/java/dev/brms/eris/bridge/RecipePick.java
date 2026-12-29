// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player is about to pick a recipe of a stonecutter or a pattern of a loom. Main thread; a
 * handler must not retain the instance.
 */
public final class RecipePick {

    /** The station. */
    public enum Kind {
        STONECUTTER,
        LOOM
    }

    private final PlayerBridge player;
    private final OpenView view;
    private final Kind kind;
    private String key;
    private boolean cancelled;

    public RecipePick(PlayerBridge player, OpenView view, Kind kind, String key) {
        this.player = Objects.requireNonNull(player, "player");
        this.view = Objects.requireNonNull(view, "view");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.key = Objects.requireNonNull(key, "key");
    }

    public PlayerBridge player() {
        return player;
    }

    public OpenView view() {
        return view;
    }

    public Kind kind() {
        return kind;
    }

    /** The recipe or banner pattern. */
    public String key() {
        return key;
    }

    public void key(String key) {
        this.key = Objects.requireNonNull(key, "key");
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
