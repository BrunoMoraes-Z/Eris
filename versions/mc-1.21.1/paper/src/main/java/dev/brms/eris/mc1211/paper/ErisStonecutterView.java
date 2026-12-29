// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.List;
import org.bukkit.entity.HumanEntity;
import org.bukkit.inventory.StonecutterInventory;
import org.bukkit.inventory.StonecuttingRecipe;
import org.bukkit.inventory.view.StonecutterView;

/** What a player has open at this station (ADR-070). */
final class ErisStonecutterView extends ErisInventoryView implements StonecutterView {

    ErisStonecutterView(
            ErisServer server,
            HumanEntity player,
            ErisInventory top,
            ErisInventory bottom,
            String title) {
        super(server, player, top, bottom, false, title);
    }

    @Override
    public StonecutterInventory getTopInventory() {
        return (StonecutterInventory) super.getTopInventory();
    }

    @Override
    public int getSelectedRecipeIndex() {
        throw Unsupported.method("StonecutterView#getSelectedRecipeIndex()");
    }

    @Override
    public List<StonecuttingRecipe> getRecipes() {
        throw Unsupported.method("StonecutterView#getRecipes()");
    }

    @Override
    public int getRecipeAmount() {
        throw Unsupported.method("StonecutterView#getRecipeAmount()");
    }
}
