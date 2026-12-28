// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** The offers an enchanting table is about to show (ADR-070). Cancelling shows none. */
public final class EnchantOffers {

    /** One offer. */
    public record Offer(String enchantmentKey, int level, int cost) {
        public Offer {
            Objects.requireNonNull(enchantmentKey, "enchantmentKey");
        }
    }

    private final PlayerBridge player;
    private final OpenView view;
    private final BlockRef table;
    private final LiveStack item;
    private final int bookshelves;
    private final List<Offer> offers;
    private boolean cancelled;

    /**
     * @param offers the three places, {@code null} for a place without an offer
     * @throws IllegalArgumentException if there are not three places
     */
    public EnchantOffers(
            PlayerBridge player,
            OpenView view,
            BlockRef table,
            LiveStack item,
            int bookshelves,
            List<Offer> offers) {
        this.player = Objects.requireNonNull(player, "player");
        this.view = Objects.requireNonNull(view, "view");
        this.table = Objects.requireNonNull(table, "table");
        this.item = Objects.requireNonNull(item, "item");
        this.bookshelves = bookshelves;
        if (offers.size() != 3) {
            throw new IllegalArgumentException("offers must have 3 places: " + offers.size());
        }
        this.offers = Arrays.asList(offers.toArray(new Offer[0]));
    }

    public PlayerBridge player() {
        return player;
    }

    public OpenView view() {
        return view;
    }

    public BlockRef table() {
        return table;
    }

    public LiveStack item() {
        return item;
    }

    public int bookshelves() {
        return bookshelves;
    }

    /** The three places, writable with {@code set}; {@code null} for none. Fixed size. */
    public List<Offer> offers() {
        return offers;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
