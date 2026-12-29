// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A use is about to damage an anvil. Main thread; a handler must not retain the instance. */
public final class AnvilDamage {

    /** The state of an anvil. */
    public enum State {
        FULL,
        CHIPPED,
        DAMAGED,
        BROKEN
    }

    private final PlayerBridge player;
    private final OpenView view;
    private State state;
    private boolean cancelled;

    public AnvilDamage(PlayerBridge player, OpenView view, State state) {
        this.player = Objects.requireNonNull(player, "player");
        this.view = Objects.requireNonNull(view, "view");
        this.state = Objects.requireNonNull(state, "state");
    }

    public PlayerBridge player() {
        return player;
    }

    public OpenView view() {
        return view;
    }

    /** What the anvil becomes. */
    public State state() {
        return state;
    }

    public void state(State state) {
        this.state = Objects.requireNonNull(state, "state");
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
