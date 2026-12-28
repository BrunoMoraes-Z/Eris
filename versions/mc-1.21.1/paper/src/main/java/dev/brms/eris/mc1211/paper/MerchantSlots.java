// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.MerchantBridge;
import dev.brms.eris.bridge.MerchantTrade;
import java.util.List;
import org.bukkit.inventory.Merchant;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.inventory.MerchantRecipe;

/**
 * A trading window's inventory: two payments and the result. Known difference from Paper: the
 * selected recipe is found by the shown result, as the game's active offer is not read.
 */
public interface MerchantSlots extends MerchantInventory {

    InventoryBridge bridge();

    ErisServer erisServer();

    private MerchantBridge merchantState() {
        return bridge().merchant().orElseThrow();
    }

    @Override
    default int getSelectedRecipeIndex() {
        return merchantState().selectedIndex();
    }

    @Override
    default MerchantRecipe getSelectedRecipe() {
        ItemSnapshot shown = bridge().peek(2);
        if (shown.isEmpty()) {
            return null;
        }
        MerchantBridge state = merchantState();
        List<MerchantTrade> trades = state.trades();
        int index = state.selectedIndex();
        MerchantTrade found = null;
        if (index >= 0 && index < trades.size() && sells(trades.get(index), shown)) {
            found = trades.get(index);
        } else {
            for (MerchantTrade trade : trades) {
                if (sells(trade, shown)) {
                    found = trade;
                    break;
                }
            }
        }
        if (found == null) {
            return null;
        }
        ErisItems items = erisServer().items();
        MerchantRecipe recipe =
                new MerchantRecipe(
                        items.stack(found.result()),
                        found.uses(),
                        found.maxUses(),
                        found.experienceReward(),
                        found.villagerExperience(),
                        found.priceMultiplier(),
                        found.demand(),
                        found.specialPrice());
        for (ItemSnapshot ingredient : found.ingredients()) {
            recipe.addIngredient(items.stack(ingredient));
        }
        return recipe;
    }

    private boolean sells(MerchantTrade trade, ItemSnapshot shown) {
        return trade.result().count() == shown.count()
                && erisServer().items().similar(trade.result(), shown);
    }

    @Override
    default Merchant getMerchant() {
        var trader = merchantState().entity().map(erisServer().objects()::entity).orElse(null);
        if (trader instanceof Merchant found) {
            return found;
        }
        throw Unsupported.method("MerchantInventory#getMerchant()");
    }
}
