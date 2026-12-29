// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player is about to put a book on a lectern. Main thread; a handler must not retain the
 * instance.
 */
public final class LecternInsert {

    private final PlayerBridge player;
    private final BlockRef block;
    private ItemSnapshot book;
    private boolean cancelled;

    public LecternInsert(PlayerBridge player, BlockRef block, ItemSnapshot book) {
        this.player = Objects.requireNonNull(player, "player");
        this.block = Objects.requireNonNull(block, "block");
        this.book = Objects.requireNonNull(book, "book");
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

    public void book(ItemSnapshot book) {
        this.book = Objects.requireNonNull(book, "book");
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
