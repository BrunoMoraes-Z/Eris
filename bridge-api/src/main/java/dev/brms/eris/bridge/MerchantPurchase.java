// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A player is about to make a trade. Never asked without a take. Main thread; a handler must not
 * retain the instance.
 */
public final class MerchantPurchase {

    private final PlayerBridge player;
    private final OpenView view;
    private MerchantTrade trade;
    private final Optional<EntityBridge> merchant;
    private boolean rewardExperience;
    private boolean countUse;
    private boolean cancelled;

    public MerchantPurchase(
            PlayerBridge player,
            OpenView view,
            MerchantTrade trade,
            Optional<EntityBridge> merchant,
            boolean rewardExperience,
            boolean countUse) {
        this.player = Objects.requireNonNull(player, "player");
        this.view = Objects.requireNonNull(view, "view");
        this.trade = Objects.requireNonNull(trade, "trade");
        this.merchant = Objects.requireNonNull(merchant, "merchant");
        this.rewardExperience = rewardExperience;
        this.countUse = countUse;
    }

    public PlayerBridge player() {
        return player;
    }

    public OpenView view() {
        return view;
    }

    public MerchantTrade trade() {
        return trade;
    }

    public void trade(MerchantTrade trade) {
        this.trade = Objects.requireNonNull(trade, "trade");
    }

    /** Empty for a trade window without an entity. */
    public Optional<EntityBridge> merchant() {
        return merchant;
    }

    public boolean rewardExperience() {
        return rewardExperience;
    }

    public void rewardExperience(boolean rewardExperience) {
        this.rewardExperience = rewardExperience;
    }

    /** Whether the trade's uses go up. */
    public boolean countUse() {
        return countUse;
    }

    public void countUse(boolean countUse) {
        this.countUse = countUse;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
