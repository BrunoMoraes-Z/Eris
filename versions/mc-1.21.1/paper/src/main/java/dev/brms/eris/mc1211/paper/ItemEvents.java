// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.ItemDespawn;
import dev.brms.eris.bridge.ItemMerge;
import org.bukkit.entity.Item;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.entity.ItemDespawnEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.entity.ItemSpawnEvent;

/**
 * The Bukkit events of item entities (ADR-044). Each handler checks for a listener before it builds
 * anything and none reads the stack: items are the most frequent spawn of the game.
 */
final class ItemEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    ItemEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    /**
     * {@code ItemSpawnEvent} declares no handler list of its own: it registers on {@code
     * EntitySpawnEvent}, so a listener for either gets it, as on Paper.
     */
    void onSpawn(EntitySpawn spawn) {
        if (!manager.wants(EntitySpawnEvent.class, spawn.vetoed())) {
            return;
        }
        Item item = server.objects().itemEntity(spawn.entity());
        ItemSpawnEvent event = new ItemSpawnEvent(item);
        manager.dispatch(event, spawn.vetoed());
        if (spawn.vetoed()) {
            return; // ADR-028: nothing a plugin writes is applied to a mod-vetoed event
        }
        spawn.cancelled(event.isCancelled());
        if (event.isCancelled() && item instanceof ErisEntity refused) {
            refused.notAdded(); // Paper hands such an entity back with isValid() false
        }
    }

    void onMerge(ItemMerge merge) {
        if (!manager.hasListeners(ItemMergeEvent.class)) {
            return;
        }
        ItemMergeEvent event =
                new ItemMergeEvent(
                        server.objects().itemEntity(merge.item()),
                        server.objects().itemEntity(merge.target()));
        manager.callEvent(event);
        if (event.isCancelled()) {
            merge.cancelled(true);
        }
    }

    void onDespawn(ItemDespawn despawn) {
        if (!manager.hasListeners(ItemDespawnEvent.class)) {
            return;
        }
        Item item = server.objects().itemEntity(despawn.item());
        ItemDespawnEvent event = new ItemDespawnEvent(item, item.getLocation());
        manager.callEvent(event);
        if (event.isCancelled()) {
            despawn.cancelled(true);
        }
    }
}
