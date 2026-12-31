// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemDespawn;
import dev.brms.eris.bridge.ItemMerge;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.ItemMixinSupport;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The item entity hooks of ADR-044 (merge, despawn) and the note of travelling entities that keeps
 * a dimension change out of the spawn hook. Each Mixin switch ({@link ItemMixinSupport}) is on only
 * while a plugin listens; travel is noted while a plugin listens for spawns.
 */
final class ErisItemHooks
        implements ItemMixinSupport.Merge, ItemMixinSupport.Despawn, ItemMixinSupport.Travel {

    private final ErisGameBridge bridge;
    private final MinecraftServer server;
    private final System.Logger logger;
    private final SimpleHookPoint<EntitySpawn> spawnHook;
    private final SimpleHookPoint<ItemMerge> mergeHook;
    private final SimpleHookPoint<ItemDespawn> despawnHook;
    private final ActivatingHookPoint<EntitySpawn> spawnActive;
    private final ActivatingHookPoint<ItemMerge> mergeActive;
    private final ActivatingHookPoint<ItemDespawn> despawnActive;
    // Main-thread only. Almost always empty: a note lives from addDuringTeleport to its join. A
    // list and not one slot, because a mod may teleport a second entity from its join listener.
    private final List<Entity> travellers = new ArrayList<>(2);
    private final Consumer<ServerTickEvent.Post> tickListener = this::onTickEnd;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // Guarded by this.
    private boolean closed;

    ErisItemHooks(
            ErisGameBridge bridge, System.Logger logger, SimpleHookPoint<EntitySpawn> spawnHook) {
        this.bridge = bridge;
        this.server = bridge.server();
        this.logger = logger;
        this.spawnHook = spawnHook;
        this.mergeHook = new SimpleHookPoint<>("entity.itemMerge", logger);
        this.despawnHook = new SimpleHookPoint<>("entity.itemDespawn", logger);
        this.spawnActive = new ActivatingHookPoint<>(spawnHook, this::sync);
        this.mergeActive = new ActivatingHookPoint<>(mergeHook, this::sync);
        this.despawnActive = new ActivatingHookPoint<>(despawnHook, this::sync);
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOWEST, false, ServerTickEvent.Post.class, tickListener);
    }

    /** The spawn hook point of the entity hooks, watched for the travel note. */
    HookPoint<EntitySpawn> spawn() {
        return spawnActive;
    }

    HookPoint<ItemMerge> merge() {
        return mergeActive;
    }

    HookPoint<ItemDespawn> despawn() {
        return despawnActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        ItemMixinSupport.set(
                mergeHook.hasSubscribers() ? this : null,
                despawnHook.hasSubscribers() ? this : null,
                spawnHook.hasSubscribers() ? this : null);
        PluginSpawnRefusal.armed(spawnHook.hasSubscribers());
    }

    synchronized void close() {
        closed = true;
        ItemMixinSupport.clear(this);
        PluginSpawnRefusal.armed(false);
        NeoForge.EVENT_BUS.unregister(tickListener);
        travellers.clear();
    }

    /** Whether {@code entity} is only changing dimension; the note is used up. */
    boolean consumeTraveller(Entity entity) {
        for (int i = 0; i < travellers.size(); i++) {
            if (travellers.get(i) == entity) {
                travellers.remove(i);
                return true;
            }
        }
        return false;
    }

    @Override
    public void travelling(Entity entity) {
        // Players never reach the spawn hook, and a note would keep them alive.
        if (!(entity instanceof ServerPlayer) && server.isSameThread()) {
            travellers.add(entity);
        }
    }

    private void onTickEnd(ServerTickEvent.Post event) {
        if (!travellers.isEmpty()) {
            travellers.clear();
        }
    }

    @Override
    public boolean mergeRefused(ItemEntity item, ItemEntity target) {
        try {
            if (!mergeHook.hasSubscribers() || PromotionGuard.active()) {
                return false;
            }
            ItemMerge payload = new ItemMerge(bridge.entity(item), bridge.entity(target));
            mergeHook.fire(payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("merge", t);
            return false;
        }
    }

    @Override
    public boolean despawnRefused(ItemEntity item) {
        try {
            if (!despawnHook.hasSubscribers() || PromotionGuard.active()) {
                return false;
            }
            ItemDespawn payload = new ItemDespawn(bridge.entity(item));
            despawnHook.fire(payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("despawn", t);
            return false;
        }
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris item hook '"
                            + what
                            + "' failed and was skipped (the game goes on): "
                            + t);
        }
    }
}
