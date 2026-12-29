// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player is about to catch an entity in a bucket. Main thread; a handler must not retain the
 * instance.
 */
public final class BucketEntity {

    private final PlayerBridge player;
    private final EntityBridge entity;
    private final ItemSnapshot bucket;
    private ItemSnapshot result;
    private final boolean offHand;
    private boolean cancelled;

    public BucketEntity(
            PlayerBridge player,
            EntityBridge entity,
            ItemSnapshot bucket,
            ItemSnapshot result,
            boolean offHand) {
        this.player = Objects.requireNonNull(player, "player");
        this.entity = Objects.requireNonNull(entity, "entity");
        this.bucket = Objects.requireNonNull(bucket, "bucket");
        this.result = Objects.requireNonNull(result, "result");
        this.offHand = offHand;
    }

    public PlayerBridge player() {
        return player;
    }

    public EntityBridge entity() {
        return entity;
    }

    public ItemSnapshot bucket() {
        return bucket;
    }

    public ItemSnapshot result() {
        return result;
    }

    public void result(ItemSnapshot result) {
        this.result = Objects.requireNonNull(result, "result");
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
