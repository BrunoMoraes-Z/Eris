// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player is about to fill or empty a flower pot. Main thread; a handler must not retain the
 * instance.
 */
public final class FlowerPot {

    private final PlayerBridge player;
    private final BlockRef block;
    private final ItemSnapshot item;
    private final boolean placing;
    private boolean cancelled;

    public FlowerPot(PlayerBridge player, BlockRef block, ItemSnapshot item, boolean placing) {
        this.player = Objects.requireNonNull(player, "player");
        this.block = Objects.requireNonNull(block, "block");
        this.item = Objects.requireNonNull(item, "item");
        this.placing = placing;
    }

    public PlayerBridge player() {
        return player;
    }

    public BlockRef block() {
        return block;
    }

    public ItemSnapshot item() {
        return item;
    }

    public boolean placing() {
        return placing;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
