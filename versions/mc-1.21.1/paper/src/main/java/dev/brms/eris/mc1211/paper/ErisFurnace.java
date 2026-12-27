// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedFurnace;
import org.bukkit.inventory.FurnaceInventory;

/**
 * A furnace state (ADR-063): the inventory and the persistent data. Burn and cook times, the recipe
 * counts and the custom name are not implemented.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public class ErisFurnace extends UnsupportedFurnace {

    ErisFurnace(ErisBlock block, ErisBlockData data, boolean placed, StateData pluginData) {
        super(block, data, placed, pluginData);
    }

    @Override
    public FurnaceInventory getInventory() {
        return (FurnaceInventory) liveInventory();
    }

    @Override
    public FurnaceInventory getSnapshotInventory() {
        return (FurnaceInventory) detachedInventory();
    }
}
