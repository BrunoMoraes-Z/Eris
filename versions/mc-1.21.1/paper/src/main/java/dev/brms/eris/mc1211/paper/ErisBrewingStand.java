// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedBrewingStand;
import org.bukkit.inventory.BrewerInventory;

/**
 * A brewing stand state (ADR-063): the inventory and the persistent data. Brewing time, fuel level
 * and the custom name are not implemented.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisBrewingStand extends UnsupportedBrewingStand {

    ErisBrewingStand(ErisBlock block, ErisBlockData data, boolean placed, StateData pluginData) {
        super(block, data, placed, pluginData);
    }

    @Override
    public BrewerInventory getInventory() {
        return (BrewerInventory) liveInventory();
    }

    @Override
    public BrewerInventory getSnapshotInventory() {
        return (BrewerInventory) detachedInventory();
    }
}
