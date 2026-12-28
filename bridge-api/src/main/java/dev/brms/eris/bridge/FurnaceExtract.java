// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A player takes from a furnace output (ADR-070). Only the experience can be changed. */
public final class FurnaceExtract {

    private final BlockRef block;
    private final PlayerBridge player;
    private final ItemSnapshot item;
    private final int amount;
    private int experience;

    public FurnaceExtract(
            BlockRef block, PlayerBridge player, ItemSnapshot item, int amount, int experience) {
        this.block = Objects.requireNonNull(block, "block");
        this.player = Objects.requireNonNull(player, "player");
        this.item = Objects.requireNonNull(item, "item");
        this.amount = amount;
        this.experience = experience;
    }

    public BlockRef block() {
        return block;
    }

    public PlayerBridge player() {
        return player;
    }

    public ItemSnapshot item() {
        return item;
    }

    public int amount() {
        return amount;
    }

    /** Never below 0. */
    public int experience() {
        return experience;
    }

    /** Setting the current value changes nothing; any other is kept in range. */
    public void experience(int experience) {
        if (experience != this.experience) {
            this.experience = Math.max(0, experience);
        }
    }
}
