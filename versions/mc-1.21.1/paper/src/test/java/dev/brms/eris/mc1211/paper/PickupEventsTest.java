// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.ArrowPickup;
import dev.brms.eris.bridge.ItemPickup;
import dev.brms.eris.bridge.ItemSnapshot;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.player.PlayerAttemptPickupItemEvent;
import org.bukkit.event.player.PlayerPickupArrowEvent;
import org.bukkit.event.player.PlayerPickupItemEvent;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The pickup events of ADR-067 over a fake bridge: order, conditions and what is written back. */
@SuppressWarnings("deprecation") // PlayerPickupItemEvent
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PickupEventsTest {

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

    private ItemPickup pickup(int count, int fits) {
        var player = new FakeBridge.FakePlayer("Probe");
        player.game = bridge;
        ItemSnapshot stack = ItemSnapshot.of("minecraft:diamond", count);
        return new ItemPickup(
                player, new FakeItems.FakeItemEntity(bridge, stack), stack, fits, false);
    }

    private List<String> recordAll() {
        List<String> seen = new ArrayList<>();
        on(PlayerAttemptPickupItemEvent.class, e -> seen.add("attempt " + e.getRemaining()));
        on(PlayerPickupItemEvent.class, e -> seen.add("player " + e.getRemaining()));
        on(EntityPickupItemEvent.class, e -> seen.add("entity " + e.getRemaining()));
        return seen;
    }

    @Test
    void theThreeEventsFireInPapersOrderWithTheRemaining() {
        List<String> seen = recordAll();
        ItemPickup pickup = pickup(10, 4);

        bridge.inventoryHooks.pickup.fire(pickup);

        assertThat(seen).containsExactly("attempt 6", "player 6", "entity 6");
        assertThat(pickup.cancelled()).isFalse();
        assertThat(pickup.flyAtPlayer()).isTrue();
    }

    @Test
    void withoutRoomOnlyTheAttemptFires() {
        List<String> seen = recordAll();

        bridge.inventoryHooks.pickup.fire(pickup(10, 0));

        assertThat(seen).containsExactly("attempt 10");
    }

    @Test
    void aCancelledAttemptEndsItAndFliesOnlyWhenAsked() {
        List<String> seen = recordAll();
        on(PlayerAttemptPickupItemEvent.class, e -> e.setCancelled(true));
        ItemPickup quiet = pickup(2, 2);
        bridge.inventoryHooks.pickup.fire(quiet);
        assertThat(seen).containsExactly("attempt 0");
        assertThat(quiet.cancelled()).isTrue();
        assertThat(quiet.flyAtPlayer()).isFalse();

        on(PlayerAttemptPickupItemEvent.class, e -> e.setFlyAtPlayer(true));
        ItemPickup flying = pickup(2, 2);
        bridge.inventoryHooks.pickup.fire(flying);
        assertThat(flying.cancelled()).isTrue();
        assertThat(flying.flyAtPlayer()).isTrue();
    }

    @Test
    void thePlayerEventsFlyAtPlayerReplacesTheAttemptsEvenWithoutAListener() {
        on(PlayerAttemptPickupItemEvent.class, e -> e.setFlyAtPlayer(false));
        ItemPickup onlyAttempt = pickup(1, 1);
        bridge.inventoryHooks.pickup.fire(onlyAttempt);
        assertThat(onlyAttempt.flyAtPlayer()).isTrue();

        ItemPickup noRoom = pickup(1, 0);
        bridge.inventoryHooks.pickup.fire(noRoom);
        assertThat(noRoom.flyAtPlayer()).isFalse();

        on(PlayerPickupItemEvent.class, e -> e.setFlyAtPlayer(false));
        ItemPickup refused = pickup(1, 1);
        bridge.inventoryHooks.pickup.fire(refused);
        assertThat(refused.flyAtPlayer()).isFalse();
        assertThat(refused.cancelled()).isFalse();
    }

    @Test
    void aCancelOfThePlayerEventEndsItAndOfTheEntityEventNeverFlies() {
        List<String> seen = recordAll();
        on(
                PlayerPickupItemEvent.class,
                e -> {
                    e.setCancelled(true);
                    e.setFlyAtPlayer(true);
                });
        ItemPickup byPlayer = pickup(1, 1);
        bridge.inventoryHooks.pickup.fire(byPlayer);
        assertThat(seen).containsExactly("attempt 0", "player 0");
        assertThat(byPlayer.cancelled()).isTrue();
        assertThat(byPlayer.flyAtPlayer()).isTrue();

        HandlerList.unregisterAll(marker);
        on(EntityPickupItemEvent.class, e -> e.setCancelled(true));
        ItemPickup byEntity = pickup(1, 1);
        bridge.inventoryHooks.pickup.fire(byEntity);
        assertThat(byEntity.cancelled()).isTrue();
        assertThat(byEntity.flyAtPlayer()).isFalse();
    }

    private static String stackOf(ItemPickup pickup) {
        return ((FakeItems.FakeItemEntity) pickup.itemEntity()).stack.toString();
    }

    @Test
    void anEditOfTheStackReachesTheEntityAndItsCountIsPapers() {
        var writes = new ArrayList<String>();
        on(
                PlayerPickupItemEvent.class,
                e -> {
                    var stack = e.getItem().getItemStack();
                    var meta = stack.getItemMeta();
                    meta.setCustomModelData(7);
                    stack.setItemMeta(meta);
                    writes.add("meta");
                });
        ItemPickup edited = pickup(5, 5);
        bridge.inventoryHooks.pickup.fire(edited);
        assertThat(stackOf(edited))
                .startsWith("5x minecraft:diamond")
                .contains("custom_model_data");

        HandlerList.unregisterAll(marker);
        on(PlayerPickupItemEvent.class, e -> e.getItem().getItemStack().setAmount(1));
        ItemPickup amount = pickup(5, 5);
        bridge.inventoryHooks.pickup.fire(amount);
        assertThat(stackOf(amount)).isEqualTo("5x minecraft:diamond");

        HandlerList.unregisterAll(marker);
        on(
                PlayerAttemptPickupItemEvent.class,
                e -> {
                    e.getItem().getItemStack().setAmount(2);
                    e.setCancelled(true);
                });
        ItemPickup attempt = pickup(5, 5);
        bridge.inventoryHooks.pickup.fire(attempt);
        assertThat(stackOf(attempt)).isEqualTo("2x minecraft:diamond");

        HandlerList.unregisterAll(marker);
        on(PlayerPickupItemEvent.class, e -> e.getItem().getItemStack());
        ItemPickup read = pickup(5, 5);
        var entity = (FakeItems.FakeItemEntity) read.itemEntity();
        ItemSnapshot before = entity.stack;
        bridge.inventoryHooks.pickup.fire(read);
        assertThat(entity.stack).isSameAs(before);
    }

    @Test
    void theSecondAndThirdEventShowOnlyWhatFits() {
        List<Integer> amounts = new ArrayList<>();
        on(
                PlayerAttemptPickupItemEvent.class,
                e -> amounts.add(e.getItem().getItemStack().getAmount()));
        on(PlayerPickupItemEvent.class, e -> amounts.add(e.getItem().getItemStack().getAmount()));
        on(
                EntityPickupItemEvent.class,
                e -> {
                    amounts.add(e.getItem().getItemStack().getAmount());
                    e.setCancelled(true);
                });
        ItemPickup pickup = pickup(10, 4);

        bridge.inventoryHooks.pickup.fire(pickup);

        assertThat(amounts).containsExactly(10, 4, 4);
        assertThat(stackOf(pickup)).isEqualTo("10x minecraft:diamond");
    }

    @Test
    void aZeroAmountOrAirOnTheEventsStackDestroysNothing() {
        for (boolean cancel : new boolean[] {false, true}) {
            HandlerList.unregisterAll(marker);
            on(
                    PlayerPickupItemEvent.class,
                    e -> {
                        var stack = e.getItem().getItemStack();
                        stack.setAmount(0);
                        assertThat(stack.getType()).isEqualTo(Material.AIR);
                        e.setCancelled(cancel);
                    });
            ItemPickup zero = pickup(5, 5);
            bridge.inventoryHooks.pickup.fire(zero);
            assertThat(stackOf(zero)).isEqualTo("5x minecraft:diamond");

            HandlerList.unregisterAll(marker);
            on(
                    PlayerPickupItemEvent.class,
                    e -> {
                        e.getItem().getItemStack().setType(Material.AIR);
                        e.setCancelled(cancel);
                    });
            ItemPickup air = pickup(5, 5);
            bridge.inventoryHooks.pickup.fire(air);
            assertThat(stackOf(air)).isEqualTo("5x minecraft:diamond");
        }
        HandlerList.unregisterAll(marker);
        on(
                PlayerAttemptPickupItemEvent.class,
                e -> {
                    e.getItem().getItemStack().setAmount(0);
                    e.setCancelled(true);
                });
        ItemPickup emptied = pickup(5, 5);
        bridge.inventoryHooks.pickup.fire(emptied);
        assertThat(((FakeItems.FakeItemEntity) emptied.itemEntity()).stack.isEmpty()).isTrue();
    }

    @Test
    void aKeptViewReadsWhatBecameOfTheStack() {
        List<org.bukkit.inventory.ItemStack> kept = new ArrayList<>();
        on(
                EntityPickupItemEvent.class,
                e -> {
                    kept.add(e.getItem().getItemStack());
                    e.setCancelled(true);
                });
        ItemPickup refused = pickup(10, 4);
        var entity = (FakeItems.FakeItemEntity) refused.itemEntity();

        bridge.inventoryHooks.pickup.fire(refused);

        assertThat(kept.get(0).getAmount()).isEqualTo(10);
        // The game changes the stack that stays on the ground: the view follows.
        entity.stack = entity.stack.withCount(7);
        assertThat(kept.get(0).getAmount()).isEqualTo(7);
    }

    @Test
    void aKeptViewEmptiedAndCountedAgainKeepsItsItem() {
        List<org.bukkit.inventory.ItemStack> kept = new ArrayList<>();
        on(
                EntityPickupItemEvent.class,
                e -> {
                    kept.add(e.getItem().getItemStack());
                    e.setCancelled(true);
                });
        ItemPickup refused = pickup(10, 4);
        var entity = (FakeItems.FakeItemEntity) refused.itemEntity();
        bridge.inventoryHooks.pickup.fire(refused);

        kept.get(0).setAmount(0);
        // As the game answers for an emptied stack: air, with nothing left of the item.
        entity.stack = ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0);
        assertThat(kept.get(0).getType()).isEqualTo(Material.AIR);
        kept.get(0).setAmount(5);

        assertThat(kept.get(0).getType()).isEqualTo(Material.DIAMOND);
        assertThat(entity.stack.toString()).startsWith("5x minecraft:diamond");

        // A stack that was really put in its place is followed.
        entity.stack = ItemSnapshot.of("minecraft:stone", 2);
        assertThat(kept.get(0).getType()).isEqualTo(Material.STONE);
    }

    @Test
    void aViewTakenBeforeAStackWasSetKeepsTheFirstObject() {
        List<org.bukkit.inventory.ItemStack> kept = new ArrayList<>();
        on(
                EntityPickupItemEvent.class,
                e -> {
                    kept.add(e.getItem().getItemStack());
                    e.getItem().setItemStack(new org.bukkit.inventory.ItemStack(Material.STONE, 2));
                    e.setCancelled(true);
                });
        ItemPickup pickup = pickup(10, 4);

        bridge.inventoryHooks.pickup.fire(pickup);

        assertThat(kept.get(0).getType()).isEqualTo(Material.DIAMOND);
        assertThat(kept.get(0).getAmount()).isEqualTo(10);
        assertThat(stackOf(pickup)).isEqualTo("2x minecraft:stone");
    }

    @Test
    void aViewKeptFromAnAllowedArrowPickupIsEmpty() {
        List<org.bukkit.inventory.ItemStack> kept = new ArrayList<>();
        on(PlayerPickupItemEvent.class, e -> kept.add(e.getItem().getItemStack()));
        var player = new FakeBridge.FakePlayer("Probe");
        player.game = bridge;
        ItemSnapshot one = ItemSnapshot.of("minecraft:arrow", 1);
        var shown = new FakeItems.FakeItemEntity(bridge, one);

        bridge.inventoryHooks.arrowPickup.fire(
                new ArrowPickup(player, new FakeItems.FakeItemEntity(bridge, one), shown));

        assertThat(kept.get(0).getAmount()).isZero();
        assertThat(shown.stack.count()).isEqualTo(1); // the platform still gives it
    }

    @Test
    void anEditedAmountOfAnArrowsItemCounts() {
        on(PlayerPickupItemEvent.class, e -> e.getItem().getItemStack().setAmount(4));
        var player = new FakeBridge.FakePlayer("Probe");
        player.game = bridge;
        ItemSnapshot one = ItemSnapshot.of("minecraft:arrow", 1);
        var shown = new FakeItems.FakeItemEntity(bridge, one);
        var arrow = new FakeItems.FakeItemEntity(bridge, one);

        bridge.inventoryHooks.arrowPickup.fire(new ArrowPickup(player, arrow, shown));

        assertThat(shown.stack.count()).isEqualTo(4);
    }

    @Test
    void anArrowPickupReachesAListenerOfTheSharedListAndCanBeCancelled() {
        assertThat(bridge.inventoryHooks.arrowPickup.hasSubscribers()).isFalse();
        assertThat(bridge.inventoryHooks.pickup.hasSubscribers()).isFalse();
        List<Event> seen = new ArrayList<>();
        on(
                PlayerPickupItemEvent.class,
                e -> {
                    seen.add(e);
                    e.setCancelled(true);
                });
        assertThat(bridge.inventoryHooks.arrowPickup.hasSubscribers()).isTrue();
        assertThat(bridge.inventoryHooks.pickup.hasSubscribers()).isTrue();

        var player = new FakeBridge.FakePlayer("Probe");
        player.game = bridge;
        var shown = new FakeItems.FakeItemEntity(bridge, ItemSnapshot.of("minecraft:arrow", 1));
        var arrow = new FakeItems.FakeItemEntity(bridge, ItemSnapshot.of("minecraft:arrow", 1));
        ArrowPickup payload = new ArrowPickup(player, arrow, shown);
        bridge.inventoryHooks.arrowPickup.fire(payload);

        assertThat(seen).hasSize(1);
        assertThat(seen.get(0)).isInstanceOf(PlayerPickupArrowEvent.class);
        PlayerPickupArrowEvent event = (PlayerPickupArrowEvent) seen.get(0);
        assertThat(event.getArrow().getUniqueId()).isEqualTo(arrow.uuid());
        assertThat(event.getItem().getItemStack().getAmount()).isEqualTo(1);
        assertThat(payload.cancelled()).isTrue();

        HandlerList.unregisterAll(marker);
        binding.reconcileHooks();
        assertThat(bridge.inventoryHooks.arrowPickup.hasSubscribers()).isFalse();
        assertThat(bridge.inventoryHooks.pickup.hasSubscribers()).isFalse();
    }
}
