// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedStorageMinecart;
import org.bukkit.Material;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;

/**
 * A chest minecart (ADR-039): an {@code InventoryHolder} entity, so a protection plugin can judge a
 * transfer that reaches it. {@code getInventory} works only for a minecart an item transfer has
 * shown, and only for as long as that very minecart is in the world. Of the other minecart members,
 * {@code getMinecartMaterial} answers and the rest throw a clear {@link
 * UnsupportedOperationException}.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "this-escape"})
public final class ErisStorageMinecart extends UnsupportedStorageMinecart
        implements ErisContainerCart {

    private final ErisServer server;
    private final EntityBridge bridge;
    private volatile Shown shown;

    /** The container of one game entity: a reloaded minecart is a new one with a new id. */
    private record Shown(InventoryBridge container, int entityId) {}

    public ErisStorageMinecart(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
    }

    @Override
    public void container(InventoryBridge found, int entityId) {
        // A late read of an old transfer must not bring its container back.
        if (bridge.entityId() == entityId) {
            this.shown = new Shown(found, entityId);
        }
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
        Shown known = shown;
        // The wrapper outlives the game entity (one per UUID): the old container of a reloaded
        // minecart, or of one that changed dimension, would swallow or duplicate items.
        if (known == null || !bridge.isAlive() || bridge.entityId() != known.entityId()) {
            throw Unsupported.method("StorageMinecart#getInventory() outside an item transfer");
        }
        return Containers.of(server, known.container(), self(), InventoryType.CHEST);
    }
}
