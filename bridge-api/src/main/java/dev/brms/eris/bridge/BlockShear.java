// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Objects;

/** A player is about to shear a block. Main thread; a handler must not retain the instance. */
public final class BlockShear {

    private final PlayerBridge player;
    private final BlockRef block;
    private final LiveStack item;
    private final boolean offHand;
    private List<ItemSnapshot> drops;
    private boolean cancelled;

    public BlockShear(
            PlayerBridge player,
            BlockRef block,
            LiveStack item,
            boolean offHand,
            List<ItemSnapshot> drops) {
        this.player = Objects.requireNonNull(player, "player");
        this.block = Objects.requireNonNull(block, "block");
        this.item = Objects.requireNonNull(item, "item");
        this.offHand = offHand;
        this.drops = List.copyOf(drops);
    }

    public PlayerBridge player() {
        return player;
    }

    public BlockRef block() {
        return block;
    }

    public LiveStack item() {
        return item;
    }

    public boolean offHand() {
        return offHand;
    }

    public List<ItemSnapshot> drops() {
        return drops;
    }

    public void drops(List<ItemSnapshot> drops) {
        this.drops = List.copyOf(drops);
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
