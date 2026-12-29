// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player is about to pick a block into the hotbar. Main thread; a handler must not retain the
 * instance.
 */
public final class PickItem {

    private final PlayerBridge player;
    private int targetSlot;
    private int sourceSlot;
    private boolean cancelled;

    public PickItem(PlayerBridge player, int targetSlot, int sourceSlot) {
        this.player = Objects.requireNonNull(player, "player");
        this.targetSlot = targetSlot;
        this.sourceSlot = sourceSlot;
    }

    public PlayerBridge player() {
        return player;
    }

    public int targetSlot() {
        return targetSlot;
    }

    /** Setting the current value changes nothing. Kept within 0 and 8. */
    public void targetSlot(int targetSlot) {
        if (targetSlot != this.targetSlot) {
            this.targetSlot = Math.min(8, Math.max(0, targetSlot));
        }
    }

    public int sourceSlot() {
        return sourceSlot;
    }

    /** Setting the current value changes nothing. Kept within 0 and 35. */
    public void sourceSlot(int sourceSlot) {
        if (sourceSlot != this.sourceSlot) {
            this.sourceSlot = Math.min(35, Math.max(0, sourceSlot));
        }
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
