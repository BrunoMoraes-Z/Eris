// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player is about to change an item frame. Main thread; a handler must not retain the instance.
 */
public final class ItemFrameChange {

    /** What happens to the frame. */
    public enum Action {
        PLACE,
        REMOVE,
        ROTATE
    }

    private final PlayerBridge player;
    private final EntityBridge frame;
    private final Action action;
    private ItemSnapshot item;
    private boolean cancelled;

    public ItemFrameChange(
            PlayerBridge player, EntityBridge frame, Action action, ItemSnapshot item) {
        this.player = Objects.requireNonNull(player, "player");
        this.frame = Objects.requireNonNull(frame, "frame");
        this.action = Objects.requireNonNull(action, "action");
        this.item = Objects.requireNonNull(item, "item");
    }

    public PlayerBridge player() {
        return player;
    }

    public EntityBridge frame() {
        return frame;
    }

    public Action action() {
        return action;
    }

    public ItemSnapshot item() {
        return item;
    }

    public void item(ItemSnapshot item) {
        this.item = Objects.requireNonNull(item, "item");
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
