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
        return Traders.recipe(erisServer(), found);
    }

    private boolean sells(MerchantTrade trade, ItemSnapshot shown) {
        return trade.result().count() == shown.count()
                && erisServer().items().similar(trade.result(), shown);
    }

    /**
     * The trader's own wrapper when it is a {@code Merchant}, as Paper; else (a mod's trader, or
     * none) a merchant read from this window.
     */
    @Override
    default Merchant getMerchant() {
        var trader = merchantState().entity().map(erisServer().objects()::entity).orElse(null);
        return trader instanceof Merchant found ? found : new ViewMerchant(erisServer(), bridge());
    }
}
