// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedChestBoat;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;

/**
 * A chest boat, a mod's included (ADR-062): a boat that is an {@code InventoryHolder}. The
 * inventory stands for the entity: it follows it through a dimension change or a reload, and once
 * the boat is gone it is empty and refuses writes.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "this-escape"})
public final class ErisChestBoat extends UnsupportedChestBoat {

    private final ErisServer server;
    private final EntityBridge bridge;

    public ErisChestBoat(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
    }

    @Override
    public Inventory getInventory() {
        return Containers.of(
                server,
                bridge.containerInventory().orElseThrow(),
                self(),
                InventoryType.CHEST);
    }

    // Lootable (ADR-051), as Paper's PaperLootableEntity: nothing is rolled.

    @Override
    public org.bukkit.loot.LootTable getLootTable() {
        return EntityLoot.table(server, bridge);
    }

    @Override
    public long getSeed() {
        return EntityLoot.seed(server, bridge);
    }

    @Override
    public void setLootTable(org.bukkit.loot.LootTable table) {
        EntityLoot.setContainerTable(server, bridge, table);
    }

    @Override
    public void setLootTable(org.bukkit.loot.LootTable table, long seed) {
        EntityLoot.setContainerTable(server, bridge, table);
        EntityLoot.setContainerSeed(server, bridge, seed);
    }

    @Override
    public void setSeed(long seed) {
        EntityLoot.setContainerSeed(server, bridge, seed);
    }

    @Override
    public org.bukkit.entity.Entity getEntity() {
        return self();
    }
}
