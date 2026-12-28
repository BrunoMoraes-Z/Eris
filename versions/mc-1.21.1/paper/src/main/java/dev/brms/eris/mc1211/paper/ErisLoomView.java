// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.List;
import org.bukkit.block.banner.PatternType;
import org.bukkit.entity.HumanEntity;
import org.bukkit.inventory.LoomInventory;
import org.bukkit.inventory.view.LoomView;

/** What a player has open at this station (ADR-070). */
final class ErisLoomView extends ErisInventoryView implements LoomView {

    ErisLoomView(
            ErisServer server,
            HumanEntity player,
            ErisInventory top,
            ErisInventory bottom,
            String title) {
        super(server, player, top, bottom, false, title);
    }

    @Override
    public LoomInventory getTopInventory() {
        return (LoomInventory) super.getTopInventory();
    }

    @Override
    public List<PatternType> getSelectablePatterns() {
        throw Unsupported.method("LoomView#getSelectablePatterns()");
    }

    @Override
    public int getSelectedPatternIndex() {
        throw Unsupported.method("LoomView#getSelectedPatternIndex()");
    }
}
