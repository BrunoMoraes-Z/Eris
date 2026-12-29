// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * An orb is about to give a player experience. Main thread; a handler must not retain the instance.
 */
public final class ExperienceGain {

    private final PlayerBridge player;
    private final EntityBridge orb;
    private int amount;

    public ExperienceGain(PlayerBridge player, EntityBridge orb, int amount) {
        this.player = Objects.requireNonNull(player, "player");
        this.orb = Objects.requireNonNull(orb, "orb");
        this.amount = amount;
    }

    public PlayerBridge player() {
        return player;
    }

    public EntityBridge orb() {
        return orb;
    }

    public int amount() {
        return amount;
    }

    /** Setting the current value changes nothing. Kept at 0 or more. */
    public void amount(int amount) {
        if (amount != this.amount) {
            this.amount = Math.max(0, amount);
        }
    }
}
