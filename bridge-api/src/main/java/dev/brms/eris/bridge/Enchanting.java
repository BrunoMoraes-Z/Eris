// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** A player is about to enchant an item (ADR-070). Cancelled: the game takes nothing. */
public final class Enchanting {

    private final PlayerBridge player;
    private final OpenView view;
    private final BlockRef table;
    private final LiveStack item;
    private final int button;
    private final Map<String, Integer> enchantments;
    private int levelCost;
    private final Optional<String> hintKey;
    private final int hintLevel;
    private boolean cancelled;

    public Enchanting(
            PlayerBridge player,
            OpenView view,
            BlockRef table,
            LiveStack item,
            int button,
            Map<String, Integer> enchantments,
            int levelCost,
            Optional<String> hintKey,
            int hintLevel) {
        this.player = Objects.requireNonNull(player, "player");
        this.view = Objects.requireNonNull(view, "view");
        this.table = Objects.requireNonNull(table, "table");
        this.item = Objects.requireNonNull(item, "item");
        this.button = button;
        this.enchantments = new LinkedHashMap<>(enchantments);
        this.levelCost = levelCost;
        this.hintKey = Objects.requireNonNull(hintKey, "hintKey");
        this.hintLevel = hintLevel;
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

    public int button() {
        return button;
    }

    /** Enchantment key to level; writable through the map itself. */
    public Map<String, Integer> enchantments() {
        return enchantments;
    }

    /** Decides only whether the player may enchant; the levels taken stay button + 1. */
    public int levelCost() {
        return levelCost;
    }

    public void levelCost(int levelCost) {
        this.levelCost = levelCost;
    }

    /** The enchantment the client was shown for this button, empty when it was shown none. */
    public Optional<String> hintKey() {
        return hintKey;
    }

    /** The level shown with {@link #hintKey()}. */
    public int hintLevel() {
        return hintLevel;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
