// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A statistic of a player is about to go up. Main thread; a handler must not retain the instance.
 */
public final class StatisticIncrement {

    private final PlayerBridge player;
    private final String typeKey;
    private final String valueKey;
    private final int oldValue;
    private final int newValue;
    private boolean cancelled;

    public StatisticIncrement(
            PlayerBridge player, String typeKey, String valueKey, int oldValue, int newValue) {
        this.player = Objects.requireNonNull(player, "player");
        this.typeKey = Objects.requireNonNull(typeKey, "typeKey");
        this.valueKey = Objects.requireNonNull(valueKey, "valueKey");
        this.oldValue = oldValue;
        this.newValue = newValue;
    }

    public PlayerBridge player() {
        return player;
    }

    public String typeKey() {
        return typeKey;
    }

    public String valueKey() {
        return valueKey;
    }

    public int oldValue() {
        return oldValue;
    }

    public int newValue() {
        return newValue;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
