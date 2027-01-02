// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A player is about to make a trade. Never asked without a take. Main thread; a handler must not
 * retain the instance.
 *
 * <p>A handler can do two different things to the trade, as on Paper. It can put another one in its
 * place ({@link #trade(MerchantTrade)}), which is for this purchase only and leaves the merchant's
 * offer and its uses alone. Or it can change the merchant's own offer ({@link #editOffer}), which
 * lasts and is the one that is paid and counted.
 */
public final class MerchantPurchase {

    private final PlayerBridge player;
    private final OpenView view;
    private MerchantTrade trade;
    private boolean replaced;
    private MerchantTrade edited;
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

    /** The trade this purchase makes: the replacement, else the merchant's own offer as edited. */
    public MerchantTrade trade() {
        return trade;
    }

    /** Replaces the trade for this purchase, also when the values are the same. */
    public void trade(MerchantTrade trade) {
        this.trade = Objects.requireNonNull(trade, "trade");
        this.replaced = true;
    }

    /** Whether {@link #trade(MerchantTrade)} was called, so the merchant's offer is not taken. */
    public boolean tradeReplaced() {
        return replaced;
    }

    /**
     * Changes the merchant's own offer. It is independent of a replacement, which stays what this
     * purchase makes. The result cannot be changed this way: the one given is ignored.
     *
     * <p>The platform writes the uses, limits, experience, prices and demand to the offer after the
     * hook, also when the purchase is cancelled or refused, and the ingredients only when this
     * purchase takes the merchant's own offer. The payments then have to pay the edited offer, or
     * the purchase is refused.
     */
    public void editOffer(MerchantTrade offer) {
        this.edited = Objects.requireNonNull(offer, "offer");
        if (!replaced) {
            this.trade = offer;
        }
    }

    /** What {@link #editOffer} was given last, empty when the merchant's offer stays as it is. */
    public Optional<MerchantTrade> editedOffer() {
        return Optional.ofNullable(edited);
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
