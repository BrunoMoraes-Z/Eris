// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A villager is about to learn or restock a trade. Main thread; a handler must not retain the
 * instance.
 */
public final class VillagerTrade {

    /** Which; only {@code REPLENISH} reads the bonus. */
    public enum Kind {
        ACQUIRE,
        REPLENISH
    }

    private final EntityBridge villager;
    private final Kind kind;
    private MerchantTrade trade;
    private int bonus;
    private boolean cancelled;

    public VillagerTrade(EntityBridge villager, Kind kind, MerchantTrade trade, int bonus) {
        this.villager = Objects.requireNonNull(villager, "villager");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.trade = Objects.requireNonNull(trade, "trade");
        this.bonus = bonus;
    }

    public EntityBridge villager() {
        return villager;
    }

    public Kind kind() {
        return kind;
    }

    public MerchantTrade trade() {
        return trade;
    }

    public void trade(MerchantTrade trade) {
        this.trade = Objects.requireNonNull(trade, "trade");
    }

    public int bonus() {
        return bonus;
    }

    /** Setting the current value changes nothing. Kept at 0 or more. */
    public void bonus(int bonus) {
        if (bonus != this.bonus) {
            this.bonus = Math.max(0, bonus);
        }
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
