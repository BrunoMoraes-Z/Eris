// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedStorageMinecart;
import org.bukkit.Material;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;

/**
 * A chest minecart (ADR-039): an {@code InventoryHolder} entity, so a protection plugin can judge a
 * transfer that reaches it. The inventory stands for the entity (ADR-062): it follows it through a
 * dimension change or a reload, and once the cart is gone it is empty and refuses writes. The
 * members of {@code Minecart} are those of {@link ErisMinecart}.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "this-escape"})
public final class ErisStorageMinecart extends UnsupportedStorageMinecart
 {

    private final ErisServer server;
    private final EntityBridge bridge;
    public ErisStorageMinecart(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
    }

    /** Fixed by the class of the cart, as Paper's {@code CraftMinecart} answers it. */
    @Override
    public Material getMinecartMaterial() {
        return Material.CHEST_MINECART;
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

    @Override
    public Inventory getInventory() {
        return Containers.of(
                server,
                bridge.containerInventory().orElseThrow(),
                self(),
                InventoryType.CHEST);
    }
}
