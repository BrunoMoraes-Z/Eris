// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player is about to turn the page of a lectern. Main thread; a handler must not retain the
 * instance.
 */
public final class LecternPage {

    private final PlayerBridge player;
    private final BlockRef block;
    private final ItemSnapshot book;
    private final int oldPage;
    private int newPage;
    private boolean cancelled;

    public LecternPage(
            PlayerBridge player, BlockRef block, ItemSnapshot book, int oldPage, int newPage) {
        this.player = Objects.requireNonNull(player, "player");
        this.block = Objects.requireNonNull(block, "block");
        this.book = Objects.requireNonNull(book, "book");
        this.oldPage = oldPage;
        this.newPage = newPage;
    }

    public PlayerBridge player() {
        return player;
    }

    public BlockRef block() {
        return block;
    }

    public ItemSnapshot book() {
        return book;
    }

    public int oldPage() {
        return oldPage;
    }

    public int newPage() {
        return newPage;
    }

    /** Setting the current value changes nothing. Kept at 0 or more. */
    public void newPage(int newPage) {
        if (newPage != this.newPage) {
            this.newPage = Math.max(0, newPage);
        }
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
