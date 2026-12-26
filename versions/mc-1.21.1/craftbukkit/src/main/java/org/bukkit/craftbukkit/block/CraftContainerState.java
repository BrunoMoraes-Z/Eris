// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.block;

import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.mc1211.paper.ErisBlockData;
import dev.brms.eris.mc1211.paper.ErisContainerState;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/** The holder state of an item transfer end on a server with the CraftBukkit facade (ADR-039). */
@SuppressWarnings({
    "unchecked",
    "deprecation",
    "removal",
    "this-escape"
}) // erased stubs inherited from the binding
public class CraftContainerState extends CraftTileState implements InventoryHolder {

    private final ErisContainerState state;

    public CraftContainerState(
            CraftBlock block, ErisBlockData data, boolean placed, ErisContainerState state) {
        super(block, data, placed, state);
        this.state = state;
        state.adoptedBy(this);
    }

    @Override
    public BlockLoot capturedLoot() {
        return state.capturedLoot();
    }

    @Override
    public Inventory getInventory() {
        return state.getInventory();
    }
}
