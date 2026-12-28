// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.AnvilState;
import dev.brms.eris.bridge.InventoryBridge;
import org.bukkit.inventory.AnvilInventory;

/** An anvil's inventory: two inputs and the result. Shared with the facade. */
@SuppressWarnings({"deprecation", "removal"})
public interface AnvilSlots extends AnvilInventory, ResultStation {

    InventoryBridge bridge();

    private AnvilState state() {
        return bridge().anvil().orElseThrow();
    }

    @Override
    default String getRenameText() {
        return state().renameText().orElse(null);
    }

    @Override
    default int getRepairCostAmount() {
        return state().itemCost();
    }

    @Override
    default void setRepairCostAmount(int amount) {
        state().itemCost(amount);
    }

    @Override
    default int getRepairCost() {
        return state().cost();
    }

    @Override
    default void setRepairCost(int levels) {
        state().cost(levels);
    }

    /** The game's own limit; a plugin cannot change it. */
    @Override
    default int getMaximumRepairCost() {
        return 40;
    }

    @Override
    default void setMaximumRepairCost(int levels) {
        throw Unsupported.method("AnvilInventory#setMaximumRepairCost(int)");
    }
}
