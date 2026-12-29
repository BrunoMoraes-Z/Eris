// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A vault or trial spawner is about to hand out loot. Main thread; a handler must not retain the
 * instance.
 */
public final class DispenseLoot {

    private final BlockRef block;
    private final Optional<PlayerBridge> player;
    private List<ItemSnapshot> items;
    private boolean cancelled;

    public DispenseLoot(BlockRef block, Optional<PlayerBridge> player, List<ItemSnapshot> items) {
        this.block = Objects.requireNonNull(block, "block");
        this.player = Objects.requireNonNull(player, "player");
        this.items = List.copyOf(items);
    }

    public BlockRef block() {
        return block;
    }

    public Optional<PlayerBridge> player() {
        return player;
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
