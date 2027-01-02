// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedAbstractVillager;
import java.util.List;
import org.bukkit.entity.HumanEntity;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.MerchantRecipe;

/**
 * A villager or wandering trader as Bukkit's {@code Merchant} (ADR-071 W1). The bridge shows a
 * merchant's trades only through the window a player has open with it, so the recipes can be read
 * while somebody trades and throw otherwise; they cannot be written.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisAbstractVillager extends UnsupportedAbstractVillager {

    public ErisAbstractVillager(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }

    private Traders.Window window() {
        return Traders.window(erisServer(), entityBridge().uuid());
    }

    /**
     * The recipes are read from the window a player has open with the villager. While nobody trades
     * there are none to read: an empty list, never an exception (ADR-071, Mob data).
     */
    @Override
    public List<MerchantRecipe> getRecipes() {
        Traders.Window window = window();
        return window == null ? List.of() : Traders.recipes(erisServer(), window.merchant());
    }

    @Override
    public MerchantRecipe getRecipe(int index) {
        Traders.Window window = window();
        List<dev.brms.eris.bridge.MerchantTrade> trades =
                window == null ? List.of() : window.merchant().trades();
        return Traders.recipe(erisServer(), trades.get(index));
    }

    @Override
    public int getRecipeCount() {
        Traders.Window window = window();
        return window == null ? 0 : window.merchant().trades().size();
    }

    @Override
    public boolean isTrading() {
        return window() != null;
    }

    @Override
    public HumanEntity getTrader() {
        Traders.Window window = window();
        return window == null ? null : erisServer().objects().player(window.player());
    }

    /** Only a platform that exposes the trader's own container answers. */
    @Override
    public Inventory getInventory() {
        return CarriedInventories.of(erisServer(), entityBridge(), self());
    }
}
