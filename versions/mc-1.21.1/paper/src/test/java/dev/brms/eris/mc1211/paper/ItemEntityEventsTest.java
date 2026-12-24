// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.InventoryPickup;
import dev.brms.eris.bridge.ItemDespawn;
import dev.brms.eris.bridge.ItemDrop;
import dev.brms.eris.bridge.ItemEndpoint;
import dev.brms.eris.bridge.ItemMerge;
import dev.brms.eris.bridge.ItemPickup;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LocationRecord;
import java.lang.management.ManagementFactory;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Item;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.entity.ItemDespawnEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The item entity events of ADR-044 over a fake bridge. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ItemEntityEventsTest {

    private static final LocationRecord AT =
            new LocationRecord("minecraft:overworld", 1, 70, 1, 0, 0);

    private final FakeBridge bridge = new FakeBridge();
    private final Listener marker = new Listener() {};
    private PaperBinding binding;
    private Plugin plugin;

    @BeforeAll
    void start(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        plugin = Bukkit.getPluginManager().getPlugin("Hello");
    }

    @AfterEach
    void forgetListeners() {
        HandlerList.unregisterAll(marker);
        binding.reconcileHooks();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private <E extends Event> void on(Class<E> type, Consumer<E> handler) {
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        marker,
                        EventPriority.NORMAL,
                        (listener, event) -> {
                            if (type.isInstance(event)) {
                                handler.accept(type.cast(event));
                            }
                        },
                        plugin);
    }

    private EntitySpawn spawnOf(EntityBridge entity) {
        return new EntitySpawn(entity, false, false, true);
    }

    private FakeItems.FakeItemEntity item() {
        return new FakeItems.FakeItemEntity(bridge, ItemSnapshot.of("minecraft:diamond", 3));
    }

    /** A mod's own item entity type: it holds a stack but its type key is not the game's. */
    private static final class ModItem extends FakeWorlds.FakeEntity {
        ModItem(FakeBridge game) {
            super(game, "mod:shiny_item", AT);
        }
    }

    @Test
    void anItemSpawnsAsItemSpawnEventForAListenerOfTheSharedList() {
        List<EntitySpawnEvent> seen = new ArrayList<>();
        on(EntitySpawnEvent.class, seen::add);

        bridge.entitySpawn.fire(spawnOf(item()));

        assertThat(seen).hasSize(1);
        assertThat(seen.get(0)).isExactlyInstanceOf(ItemSpawnEvent.class);
        assertThat(((ItemSpawnEvent) seen.get(0)).getEntity().getItemStack().getAmount())
                .isEqualTo(3);
    }

    @Test
    void aModItemTypeIsAnItemToo() {
        List<ItemSpawnEvent> seen = new ArrayList<>();
        on(ItemSpawnEvent.class, seen::add);

        bridge.entitySpawn.fire(spawnOf(new ModItem(bridge)));

        assertThat(seen).hasSize(1);
        assertThat(seen.get(0).getEntity()).isInstanceOf(Item.class);
    }

    @Test
    void aCancelledSpawnIsWrittenBackAndTheEntityIsNotValid() {
        List<ItemSpawnEvent> seen = new ArrayList<>();
        on(
                ItemSpawnEvent.class,
                event -> {
                    seen.add(event);
                    event.setCancelled(true);
                });
        EntitySpawn spawn = spawnOf(item());

        bridge.entitySpawn.fire(spawn);

        assertThat(spawn.cancelled()).isTrue();
        assertThat(seen.get(0).getEntity().isValid()).isFalse();
    }

    @Test
    void mergeAndDespawnCarryTheRightEntitiesAndCancels() {
        var from = item();
        var into = item();
        List<ItemMergeEvent> merges = new ArrayList<>();
        List<ItemDespawnEvent> despawns = new ArrayList<>();
        on(
                ItemMergeEvent.class,
                event -> {
                    merges.add(event);
                    event.setCancelled(true);
                });
        on(
                ItemDespawnEvent.class,
                event -> {
                    despawns.add(event);
                    event.setCancelled(true);
                });
        ItemMerge merge = new ItemMerge(from, into);
        ItemDespawn despawn = new ItemDespawn(from);

        bridge.itemMerge.fire(merge);
        bridge.itemDespawn.fire(despawn);

        assertThat(merges.get(0).getEntity().getUniqueId()).isEqualTo(from.uuid());
        assertThat(merges.get(0).getTarget().getUniqueId()).isEqualTo(into.uuid());
        assertThat(merge.cancelled()).isTrue();
        assertThat(despawns.get(0).getLocation().getY()).isEqualTo(64);
        assertThat(despawn.cancelled()).isTrue();
    }

    @Test
    void theHooksAreSubscribedOnlyWhileAPluginListens() {
        assertThat(bridge.itemMerge.hasSubscribers()).isFalse();
        assertThat(bridge.itemDespawn.hasSubscribers()).isFalse();
        assertThat(bridge.entitySpawn.hasSubscribers()).isFalse();

        on(ItemSpawnEvent.class, event -> {});
        assertThat(bridge.entitySpawn.hasSubscribers()).isTrue();
        assertThat(bridge.itemMerge.hasSubscribers()).isFalse();
        on(ItemMergeEvent.class, event -> {});
        on(ItemDespawnEvent.class, event -> {});
        assertThat(bridge.itemMerge.hasSubscribers()).isTrue();
        assertThat(bridge.itemDespawn.hasSubscribers()).isTrue();

        HandlerList.unregisterAll(marker);
        binding.reconcileHooks();
        assertThat(bridge.itemMerge.hasSubscribers()).isFalse();
        assertThat(bridge.itemDespawn.hasSubscribers()).isFalse();
    }

    /** GriefPrevention's lock: written at the spawn, read at the merge and at the pickup. */
    @Test
    void metadataSetAtTheSpawnSurvivesTheWrapperForMergeAndPickup() throws InterruptedException {
        for (EntityBridge entity : List.of(item(), new ModItem(bridge))) {
            List<WeakReference<Item>> spawned = new ArrayList<>();
            List<String> owners = new ArrayList<>();
            on(
                    ItemSpawnEvent.class,
                    event -> {
                        event.getEntity()
                                .setMetadata("owner", new FixedMetadataValue(plugin, "alice"));
                        spawned.add(new WeakReference<>(event.getEntity()));
                    });
            on(ItemMergeEvent.class, event -> owners.add(owner(event.getEntity())));
            on(InventoryPickupItemEvent.class, event -> owners.add(owner(event.getItem())));

            on(PlayerDropItemEvent.class, event -> owners.add(owner(event.getItemDrop())));
            on(EntityPickupItemEvent.class, event -> owners.add(owner(event.getItem())));
            var player = new FakeBridge.FakePlayer("Probe");
            player.game = bridge;
            ItemSnapshot stack = ItemSnapshot.of("minecraft:diamond", 1);

            bridge.entitySpawn.fire(spawnOf(entity));
            for (int i = 0; i < 50 && spawned.get(0).get() != null; i++) {
                System.gc();
                Thread.sleep(10);
            }
            bridge.itemMerge.fire(new ItemMerge(entity, item()));
            bridge.inventoryHooks.pickupItem.fire(
                    new InventoryPickup(
                            new ItemEndpoint.Entity(
                                    item(), Optional.of(bridge.items.createContainer(9))),
                            entity));
            bridge.inventoryHooks.drop.fire(new ItemDrop(player, entity, stack));
            bridge.inventoryHooks.pickup.fire(new ItemPickup(player, entity, stack));

            assertThat(owners)
                    .as(entity.typeKey())
                    .containsExactly("alice", "alice", "alice", "alice");
            HandlerList.unregisterAll(marker);
            binding.reconcileHooks();
        }
    }

    private static String owner(Item item) {
        return item.getMetadata("owner").stream().map(v -> v.asString()).findFirst().orElse("none");
    }

    /**
     * ADR-044 performance: 400 B with an empty listener, the platform's payload included (160 B for
     * a merge, 104 B for a despawn, 32 B for a spawn). The spawn is measured with an item never
     * seen before, which is what the game produces.
     */
    @Test
    void theItemEventsStayInTheAllocationBudget() {
        on(ItemSpawnEvent.class, event -> {});
        on(ItemMergeEvent.class, event -> {});
        on(ItemDespawnEvent.class, event -> {});
        var from = item();
        var into = item();
        int calls = 2_000;
        List<EntitySpawn> fresh = new ArrayList<>(calls * 12);
        for (int i = 0; i < calls * 12; i++) {
            fresh.add(spawnOf(item()));
        }
        int[] next = {0};

        double spawn = bytes(calls, () -> bridge.entitySpawn.fire(fresh.get(next[0]++)));
        ItemMerge merge = new ItemMerge(from, into);
        double merged = bytes(calls, () -> bridge.itemMerge.fire(merge));
        ItemDespawn despawn = new ItemDespawn(from);
        double despawned = bytes(calls, () -> bridge.itemDespawn.fire(despawn));

        System.out.printf(
                "item events, binding bytes per call: spawn %.0f, merge %.0f, despawn %.0f%n",
                spawn, merged, despawned);
        assertThat(spawn).isLessThan(400 - 32);
        assertThat(merged).isLessThan(400 - 160);
        assertThat(despawned).isLessThan(400 - 104);
    }

    private static double bytes(int calls, Runnable operation) {
        var threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        double best = Double.MAX_VALUE;
        for (int round = 0; round < 12; round++) {
            long before = threads.getCurrentThreadAllocatedBytes();
            for (int i = 0; i < calls; i++) {
                operation.run();
            }
            best =
                    Math.min(
                            best,
                            (threads.getCurrentThreadAllocatedBytes() - before) / (double) calls);
        }
        return best;
    }
}
