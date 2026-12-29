// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.entity.HumanEntity;
import org.bukkit.inventory.Merchant;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.inventory.view.MerchantView;

/** What a player has open at this station (ADR-070). */
final class ErisMerchantView extends ErisInventoryView implements MerchantView {

    ErisMerchantView(
            ErisServer server,
            HumanEntity player,
            ErisInventory top,
            ErisInventory bottom,
            String title) {
        super(server, player, top, bottom, false, title);
    }

    @Override
    public MerchantInventory getTopInventory() {
        return (MerchantInventory) super.getTopInventory();
    }

    @Override
    public Merchant getMerchant() {
        return getTopInventory().getMerchant();
    }
}
