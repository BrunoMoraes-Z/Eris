// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.entity.HumanEntity;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.view.AnvilView;

/** What a player has open at this station (ADR-070). */
@SuppressWarnings({"deprecation", "removal"})
final class ErisAnvilView extends ErisInventoryView implements AnvilView {

    ErisAnvilView(
            ErisServer server,
            HumanEntity player,
            ErisInventory top,
            ErisInventory bottom,
            String title) {
        super(server, player, top, bottom, false, title);
    }

    @Override
    public AnvilInventory getTopInventory() {
        return (AnvilInventory) super.getTopInventory();
    }

    @Override
    public String getRenameText() {
        return getTopInventory().getRenameText();
    }

    @Override
    public int getRepairItemCountCost() {
        return getTopInventory().getRepairCostAmount();
    }

    @Override
    public int getRepairCost() {
        return getTopInventory().getRepairCost();
    }

    @Override
    public int getMaximumRepairCost() {
        return getTopInventory().getMaximumRepairCost();
    }

    @Override
    public void setRepairItemCountCost(int amount) {
        getTopInventory().setRepairCostAmount(amount);
    }

    @Override
    public void setRepairCost(int levels) {
        getTopInventory().setRepairCost(levels);
    }

    @Override
    public void setMaximumRepairCost(int levels) {
        getTopInventory().setMaximumRepairCost(levels);
    }

    @Override
    public boolean bypassesEnchantmentLevelRestriction() {
        return false;
    }

    @Override
    public void bypassEnchantmentLevelRestriction(boolean bypass) {
        throw Unsupported.method("AnvilView#bypassEnchantmentLevelRestriction(boolean)");
    }
}
