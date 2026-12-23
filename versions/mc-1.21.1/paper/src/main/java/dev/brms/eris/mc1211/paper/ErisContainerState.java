// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockLoot;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/**
 * The holder of a transfer end that has no typed state (ADR-039): a barrel, a furnace, a mod's
 * machine. It is a {@code BlockState}, which is what WorldGuard judges, and an {@code
 * InventoryHolder}, which is what {@code Inventory#getHolder} returns. Only the holder of an event
 * is this class; {@code Block#getState} is unchanged.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisContainerState extends ErisBlockState implements InventoryHolder {

    private final BlockLoot loot;
    private volatile InventoryHolder holder = this;

    ErisContainerState(ErisBlock block, ErisBlockData data, boolean placed, BlockLoot loot) {
        super(block, data, placed);
        this.loot = loot;
    }

    /** The object plugins hold when this one only does the work for it (the CraftBukkit facade). */
    public void adoptedBy(InventoryHolder outer) {
        this.holder = outer;
    }

    @Override
    public BlockLoot capturedLoot() {
        return loot;
    }

    @Override
    public Inventory getInventory() {
        return Containers.of(this, holder, InventoryType.CHEST);
    }
}
