// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A real player is about to take the book from a lectern through its screen (ADR-062). Bukkit:
 * {@code PlayerTakeLecternBookEvent}. Fired after the game's build permission test. A cancel leaves
 * the book there.
 *
 * <p>Main-thread confined: a handler must not retain the instance.
 */
public final class LecternTake {

    private final PlayerBridge player;
    private final BlockRef lectern;
    private final ItemSnapshot book;
    private boolean cancelled;

    public LecternTake(PlayerBridge player, BlockRef lectern, ItemSnapshot book) {
        this.player = Objects.requireNonNull(player, "player");
        this.lectern = Objects.requireNonNull(lectern, "lectern");
        this.book = Objects.requireNonNull(book, "book");
    }

    public PlayerBridge player() {
        return player;
    }

    public BlockRef lectern() {
        return lectern;
    }

    /** The book on the lectern, read-only; the empty snapshot when there is none any more. */
    public ItemSnapshot book() {
        return book;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
