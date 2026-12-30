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

    private Traders.Window open(String member) {
        Traders.Window window = window();
        if (window == null) {
            throw Unsupported.method("Merchant#" + member + " while nobody is trading");
        }
        return window;
    }

    @Override
    public List<MerchantRecipe> getRecipes() {
        return Traders.recipes(erisServer(), open("getRecipes").merchant());
    }

    @Override
    public MerchantRecipe getRecipe(int index) {
        return Traders.recipe(erisServer(), open("getRecipe").merchant().trades().get(index));
    }

    @Override
    public int getRecipeCount() {
        return open("getRecipeCount").merchant().trades().size();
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
        var inventory =
                entityBridge()
                        .containerInventory()
                        .orElseThrow(() -> Unsupported.method("AbstractVillager#getInventory"));
        return erisServer().objects().inventory(inventory, this);
    }
}
