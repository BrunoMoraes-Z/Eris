// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.bridge.EntityBridge;
import org.bukkit.loot.LootTable;

/**
 * The {@code Lootable} members of an entity over the bridge (ADR-051). Table and seed are written
 * apart: the table a mob answers may be its type's own, and writing it back would fix it.
 *
 * <p>The bridge reads loot on the server thread only, so these reads are refused off it, where
 * Paper reads racily.
 */
final class EntityLoot {

    private EntityLoot() {}

    private static BlockLoot read(ErisServer server, EntityBridge entity) {
        AsyncGuard.catchOp(server, "entity loot table");
        return entity.loot().orElse(null);
    }

    static LootTable table(ErisServer server, EntityBridge entity) {
        return ErisLootableState.tableOf(read(server, entity));
    }

    static long seed(ErisServer server, EntityBridge entity) {
        BlockLoot loot = read(server, entity);
        return loot == null ? 0 : loot.seed();
    }

    private static String key(LootTable table) {
        return table == null ? null : table.getKey().toString();
    }

    /** A mob's write: nothing can refuse it, so off the server thread it is queued. */
    static void setMobTable(ErisServer server, EntityBridge mob, LootTable table) {
        String key = key(table);
        AsyncGuard.run(server, "Lootable#setLootTable", () -> mob.setLootTable(key));
    }

    static void setMobSeed(ErisServer server, EntityBridge mob, long seed) {
        AsyncGuard.run(server, "Lootable#setSeed", () -> mob.setLootSeed(seed));
    }

    /**
     * A container entity's table. One on an entity that holds items is refused: the game saves the
     * table or the items, so the items would be lost. Paper patches the game to save both.
     */
    static void setContainerTable(ErisServer server, EntityBridge entity, LootTable table) {
        AsyncGuard.catchOp(server, "entity loot table");
        if (!entity.setLootTable(key(table)) && table != null && entity.loot().isPresent()) {
            throw Unsupported.method(
                    "Lootable#setLootTable on a container entity that holds items");
        }
    }

    static void setContainerSeed(ErisServer server, EntityBridge entity, long seed) {
        AsyncGuard.catchOp(server, "entity loot table");
        entity.setLootSeed(seed);
    }
}
