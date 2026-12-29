// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.LootFill;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.HumanEntity;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.BlockInventoryHolder;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.loot.LootContext;

/** {@code LootGenerateEvent} (ADR-070 track L). Nothing is built while nobody listens. */
final class LootEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    LootEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    void onLoot(LootFill fill) {
        if (!manager.hasListeners(LootGenerateEvent.class)) {
            return;
        }
        NamespacedKey key = NamespacedKey.fromString(fill.tableKey());
        if (key == null) {
            return;
        }
        ErisWorld world = server.objects().world(fill.world());
        LocationRecord at = fill.at();
        Entity entity = entity(fill.entity().orElse(null));
        HumanEntity killer =
                entity(fill.killer().orElse(null)) instanceof HumanEntity human ? human : null;
        LootContext context =
                new LootContext.Builder(new Location(world, at.x(), at.y(), at.z()))
                        .luck(fill.luck())
                        .lootedEntity(entity)
                        .killer(killer)
                        .build();
        List<ItemStack> handed = new ArrayList<>(fill.items().size());
        for (ItemSnapshot item : fill.items()) {
            handed.add(server.items().stack(item));
        }
        LootGenerateEvent event =
                new LootGenerateEvent(
                        world,
                        entity,
                        holder(fill.container().orElse(null)),
                        new ErisLootTable(key),
                        context,
                        new ArrayList<>(handed),
                        fill.plugin());
        manager.callEvent(event);
        fill.cancelled(event.isCancelled());
        if (!event.isCancelled()) {
            write(fill.items(), handed, event.getLoot());
        }
    }

    private Entity entity(EntityBridge entity) {
        return entity == null ? null : server.objects().entity(entity);
    }

    /**
     * Paper's holder: the container's own, so one half of a double chest is that half's {@code
     * Chest}. A container that is neither a block nor an entity has none.
     */
    private InventoryHolder holder(InventoryBridge container) {
        if (container == null) {
            return null;
        }
        if (container.holderBlock().orElse(null) instanceof LocationRecord at) {
            ErisBlock block = (ErisBlock) server.objects().location(at).getBlock();
            var state = block.holderState();
            if (state instanceof InventoryHolder holder) {
                return holder;
            }
            if (block.getType().isAir() || block.isLiquid()) {
                return removed(block, container);
            }
            return (InventoryHolder) server.objects().containerState((ErisBlockState) state);
        }
        return entity(container.holderEntity().orElse(null)) instanceof InventoryHolder holder
                ? holder
                : null;
    }

    /**
     * A container broken before its loot rolled. Paper still hands out the state of its block
     * entity; the binding has no typed state for a block that is gone, so it gives the position and
     * the inventory only.
     */
    private InventoryHolder removed(ErisBlock block, InventoryBridge container) {
        return new BlockInventoryHolder() {
            @Override
            public Block getBlock() {
                return block;
            }

            @Override
            public Inventory getInventory() {
                return server.objects().newInventory(container, this);
            }
        };
    }

    /**
     * Writes back only what the plugin changed. An entry it left alone keeps its snapshot, so that
     * the game's own stack goes on into the container.
     */
    private void write(List<ItemSnapshot> items, List<ItemStack> handed, List<ItemStack> after) {
        List<ItemSnapshot> before = new ArrayList<>(items);
        List<ItemSnapshot> now = new ArrayList<>(after.size());
        for (ItemStack stack : after) {
            if (stack == null || stack.getType().isAir()) {
                continue;
            }
            ItemSnapshot snapshot = server.items().snapshotOf(stack);
            for (int i = 0; i < handed.size(); i++) {
                if (handed.get(i) == stack && snapshot.equals(before.get(i))) {
                    snapshot = before.get(i);
                    break;
                }
            }
            now.add(snapshot);
        }
        items.clear();
        items.addAll(now);
    }
}
