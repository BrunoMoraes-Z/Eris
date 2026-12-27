// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.mc1211.paper.generated.UnsupportedHopper;
import org.bukkit.inventory.Inventory;

/**
 * A hopper state (ADR-039, ADR-063): protection plugins branch on {@code instanceof Hopper}. The
 * transfer cooldown and lock are not implemented.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisHopper extends UnsupportedHopper {

    ErisHopper(
            ErisBlock block,
            ErisBlockData data,
            boolean placed,
            BlockLoot captured,
            StateData pluginData) {
        super(block, data, placed, pluginData);
        initLoot(captured);
    }

    /**
     * As before ADR-063, a broken hopper answers an inventory without slots rather than failing.
     */
    @Override
    public Inventory getInventory() {
        return Containers.of(this, holder(), org.bukkit.event.inventory.InventoryType.HOPPER);
    }
}
