// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player is about to save or sign a book. Main thread; a handler must not retain the instance.
 */
public final class BookEdit {

    private final PlayerBridge player;
    private final int slot;
    private final ItemSnapshot previous;
    private ItemSnapshot current;
    private boolean signing;
    private boolean cancelled;

    public BookEdit(
            PlayerBridge player,
            int slot,
            ItemSnapshot previous,
            ItemSnapshot current,
            boolean signing) {
        this.player = Objects.requireNonNull(player, "player");
        this.slot = slot;
        this.previous = Objects.requireNonNull(previous, "previous");
        this.current = Objects.requireNonNull(current, "current");
        this.signing = signing;
    }

    public PlayerBridge player() {
        return player;
    }

    public int slot() {
        return slot;
    }

    public ItemSnapshot previous() {
        return previous;
    }

    public ItemSnapshot current() {
        return current;
    }

    public void current(ItemSnapshot current) {
        this.current = Objects.requireNonNull(current, "current");
    }

    public boolean signing() {
        return signing;
    }

    public void signing(boolean signing) {
        this.signing = signing;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
