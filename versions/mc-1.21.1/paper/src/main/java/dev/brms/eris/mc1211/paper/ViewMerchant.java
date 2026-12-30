// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.InventoryBridge;
import java.util.List;
import org.bukkit.entity.HumanEntity;
import org.bukkit.inventory.Merchant;
import org.bukkit.inventory.MerchantRecipe;

/**
 * The merchant of a trading window whose trader has no {@code Merchant} wrapper: a mod's trader, or
 * a merchant without an entity. Read from the window, so that a plugin's read in {@code
 * TradeSelectEvent} never throws; it cannot be written.
 */
final class ViewMerchant implements Merchant {

    private final ErisServer server;
    private final InventoryBridge window;

    ViewMerchant(ErisServer server, InventoryBridge window) {
        this.server = server;
        this.window = window;
    }

    @Override
    public List<MerchantRecipe> getRecipes() {
        return Traders.recipes(server, window.merchant().orElseThrow());
    }

    @Override
    public void setRecipes(List<MerchantRecipe> recipes) {
        throw Unsupported.method("Merchant#setRecipes");
    }

    @Override
    public MerchantRecipe getRecipe(int index) {
        return Traders.recipe(server, window.merchant().orElseThrow().trades().get(index));
    }

    @Override
    public void setRecipe(int index, MerchantRecipe recipe) {
        throw Unsupported.method("Merchant#setRecipe");
    }

    @Override
    public int getRecipeCount() {
        return window.merchant().orElseThrow().trades().size();
    }

    @Override
    public boolean isTrading() {
        return getTrader() != null;
    }

    @Override
    public HumanEntity getTrader() {
        Traders.Window open = Traders.find(server, found -> found.top().equals(window));
        return open == null ? null : server.objects().player(open.player());
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ViewMerchant merchant && merchant.window.equals(window);
    }

    @Override
    public int hashCode() {
        return window.hashCode();
    }
}
