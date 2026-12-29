// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player is about to place an entity with an item. Main thread; a handler must not retain the
 * instance.
 */
public final class EntityPlacement {

    private final PlayerBridge player;
    private final EntityBridge entity;
    private final BlockRef block;
    private final BlockSide side;
    private final boolean offHand;
    private boolean cancelled;

    public EntityPlacement(
            PlayerBridge player,
            EntityBridge entity,
            BlockRef block,
            BlockSide side,
            boolean offHand) {
        this.player = Objects.requireNonNull(player, "player");
        this.entity = Objects.requireNonNull(entity, "entity");
        this.block = Objects.requireNonNull(block, "block");
        this.side = Objects.requireNonNull(side, "side");
        this.offHand = offHand;
    }

    public PlayerBridge player() {
        return player;
    }

    public EntityBridge entity() {
        return entity;
    }

    public BlockRef block() {
        return block;
    }

    public BlockSide side() {
        return side;
    }

    public boolean offHand() {
        return offHand;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
