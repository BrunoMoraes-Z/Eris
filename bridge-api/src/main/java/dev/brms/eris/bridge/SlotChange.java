// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A slot of a player's inventory changed. Main thread; a handler must not retain the instance. */
public final class SlotChange {

    private final PlayerBridge player;
    private final int rawSlot;
    private final ItemSnapshot previous;
    private final ItemSnapshot current;
    private boolean triggerAdvancements;

    public SlotChange(
            PlayerBridge player,
            int rawSlot,
            ItemSnapshot previous,
            ItemSnapshot current,
            boolean triggerAdvancements) {
        this.player = Objects.requireNonNull(player, "player");
        this.rawSlot = rawSlot;
        this.previous = Objects.requireNonNull(previous, "previous");
        this.current = Objects.requireNonNull(current, "current");
        this.triggerAdvancements = triggerAdvancements;
    }

    public PlayerBridge player() {
        return player;
    }

    /** The slot's index in the player's own menu. */
    public int rawSlot() {
        return rawSlot;
    }

    public ItemSnapshot previous() {
        return previous;
    }

    public ItemSnapshot current() {
        return current;
    }

    public boolean triggerAdvancements() {
        return triggerAdvancements;
    }

    public void triggerAdvancements(boolean triggerAdvancements) {
        this.triggerAdvancements = triggerAdvancements;
    }
}
