// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Objects;

/**
 * A player is about to harvest a block without breaking it. Main thread; a handler must not retain
 * the instance.
 */
public final class BlockHarvest {

    private final PlayerBridge player;
    private final BlockRef block;
    private final boolean offHand;
    private List<ItemSnapshot> items;
    private boolean cancelled;

    public BlockHarvest(
            PlayerBridge player, BlockRef block, boolean offHand, List<ItemSnapshot> items) {
        this.player = Objects.requireNonNull(player, "player");
        this.block = Objects.requireNonNull(block, "block");
        this.offHand = offHand;
        this.items = List.copyOf(items);
    }

    public PlayerBridge player() {
        return player;
    }

    public BlockRef block() {
        return block;
    }

    public boolean offHand() {
        return offHand;
    }

    public List<ItemSnapshot> items() {
        return items;
    }

    public void items(List<ItemSnapshot> items) {
        this.items = List.copyOf(items);
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
