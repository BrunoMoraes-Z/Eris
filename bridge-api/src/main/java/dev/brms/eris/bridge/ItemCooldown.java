// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A cooldown is about to start on an item. Main thread; a handler must not retain the instance. */
public final class ItemCooldown {

    private final PlayerBridge player;
    private final String itemKey;
    private int ticks;
    private boolean cancelled;

    public ItemCooldown(PlayerBridge player, String itemKey, int ticks) {
        this.player = Objects.requireNonNull(player, "player");
        this.itemKey = Objects.requireNonNull(itemKey, "itemKey");
        this.ticks = ticks;
    }

    public PlayerBridge player() {
        return player;
    }

    public String itemKey() {
        return itemKey;
    }

    public int ticks() {
        return ticks;
    }

    /** Setting the current value changes nothing. Kept at 0 or more. */
    public void ticks(int ticks) {
        if (ticks != this.ticks) {
            this.ticks = Math.max(0, ticks);
        }
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
