// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.DeathDrops;
import dev.brms.eris.bridge.EntityDeath;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerDeath;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** {@code getDrops()} and the item-loss rule of ADR-044 over a fake bridge. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DeathDropsEventTest {

    private static final ItemSnapshot DIAMOND = ItemSnapshot.of("minecraft:diamond", 5);
    private static final ItemSnapshot STONE = ItemSnapshot.of("minecraft:stone", 64);

    private final FakeBridge bridge = new FakeBridge();
    private final Listener marker = new Listener() {};
    private final List<String> warnings = new ArrayList<>();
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
                        bridge, getClass().getClassLoader(), plugins, new Recorder(warnings));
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

    /** A logger that keeps the warnings. */
    private record Recorder(List<String> warnings) implements System.Logger {
        @Override
        public String getName() {
            return "eris-test";
        }

        @Override
        public boolean isLoggable(Level level) {
            return true;
        }

        @Override
        public void log(
                Level level, java.util.ResourceBundle bundle, String msg, Throwable thrown) {
            if (level == Level.WARNING) {
                warnings.add(msg);
            }
        }

        @Override
        public void log(
                Level level, java.util.ResourceBundle bundle, String format, Object... args) {
            if (level == Level.WARNING) {
                warnings.add(format);
            }
        }
    }

    private <E extends Event> void on(Class<E> type, EventPriority priority, Consumer<E> handler) {
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        marker,
                        priority,
                        (listener, event) -> {
                            if (type.isInstance(event)) {
                                handler.accept(type.cast(event));
                            }
                        },
                        plugin);
    }

    private <E extends Event> void on(Class<E> type, Consumer<E> handler) {
        on(type, EventPriority.NORMAL, handler);
    }

    private final AtomicInteger reads = new AtomicInteger();

    private DeathDrops drops(ItemSnapshot... stacks) {
        reads.set(0);
        return new DeathDrops(
                stacks.length,
                index -> {
                    reads.incrementAndGet();
                    return stacks[index];
                });
    }

    private LivingEntityBridge zombie() {
        return new FakeWorlds.FakeLiving(
                bridge,
                "minecraft:zombie",
                new LocationRecord("minecraft:overworld", 1, 65, 1, 0, 0));
    }

    private DeathDrops mobDies(ItemSnapshot... stacks) {
        DeathDrops drops = drops(stacks);
        bridge.entityDeath.fire(
                new EntityDeath(zombie(), "minecraft:fall", Optional.empty(), drops));
        return drops;
    }

    /** A fake player: a PlayerBridge whose drops already left it. */
    private DeathDrops fakePlayerDies(ItemSnapshot... stacks) {
        DeathDrops drops = drops(stacks);
        var player = new FakeBridge.FakePlayer("Probe");
        player.game = bridge;
        bridge.entityDeath.fire(new EntityDeath(player, "minecraft:fall", Optional.empty(), drops));
        return drops;
    }

    /** A real player with {@code stacks} in the first slots, listed as the platform lists them. */
    private PlayerDeath realDeath(boolean keeps, ItemSnapshot... stacks) {
        var player = new FakeBridge.FakePlayer("Probe");
        player.game = bridge;
        for (int i = 0; i < stacks.length; i++) {
            player.inventory().set(i, stacks[i]);
        }
        return new PlayerDeath(
                player,
                "minecraft:fall",
                Optional.empty(),
                keeps ? drops() : listed(player, stacks),
                keeps);
    }

    /** As the platform lists a real player's drops: the stack objects recorded before the event. */
    private DeathDrops listed(FakeBridge.FakePlayer player, ItemSnapshot... stacks) {
        LiveStack[] recorded = new LiveStack[stacks.length];
        for (int i = 0; i < stacks.length; i++) {
            recorded[i] = player.inventory().live(i);
        }
        reads.set(0);
        return new DeathDrops(
                stacks.length,
                index -> {
                    reads.incrementAndGet();
                    return stacks[index];
                },
                index -> recorded[index]);
    }

    private PlayerDeath playerDies(boolean keeps, ItemSnapshot... stacks) {
        PlayerDeath death = realDeath(keeps, stacks);
        bridge.playerDeath.fire(death);
        return death;
    }

    private DeathDrops edit(Consumer<List<ItemStack>> change) {
        on(EntityDeathEvent.class, event -> change.accept(event.getDrops()));
        return mobDies(DIAMOND, STONE, STONE);
    }

    private static List<Integer> removed(DeathDrops drops) {
        List<Integer> removed = new ArrayList<>();
        for (int i = 0; i < drops.size(); i++) {
            if (drops.isRemoved(i)) {
                removed.add(i);
            }
        }
        return removed;
    }

    @Test
    void aListenerThatDoesNotReadTheDropsCopiesNoStack() {
        List<Integer> sizes = new ArrayList<>();
        on(
                EntityDeathEvent.class,
                event -> {
                    sizes.add(event.getDrops().size());
                    assertThat(event.getDrops().isEmpty()).isFalse();
                });

        DeathDrops drops = mobDies(DIAMOND, STONE);

        assertThat(sizes).containsExactly(2);
        assertThat(reads).hasValue(0);
        assertThat(drops.edited()).isFalse();
    }

    @Test
    void readingWithoutChangingEditsNothing() {
        DeathDrops drops = edit(list -> list.forEach(ItemStack::getType));

        assertThat(reads).hasValue(3);
        assertThat(drops.edited()).isFalse();
    }

    @Test
    void clearRemovesEveryDrop() {
        assertThat(removed(edit(List::clear))).containsExactly(0, 1, 2);
    }

    @Test
    void removeOfAnEqualStackRemovesOneOfTheTwo() {
        DeathDrops drops = edit(list -> list.remove(new ItemStack(Material.STONE, 64)));

        assertThat(removed(drops)).containsExactly(1);
        assertThat(drops.addedItems()).isEmpty();
    }

    @Test
    void removeIfAndTheIteratorRemove() {
        assertThat(removed(edit(list -> list.removeIf(s -> s.getType() == Material.STONE))))
                .containsExactly(1, 2);
        HandlerList.unregisterAll(marker);
        DeathDrops drops =
                edit(list -> {
                    var each = list.iterator();
                    each.next();
                    each.remove();
                });
        assertThat(removed(drops)).containsExactly(0);
    }

    @Test
    void setIsARemovalAndAnAddition() {
        DeathDrops drops = edit(list -> list.set(0, new ItemStack(Material.STONE, 2)));

        assertThat(removed(drops)).containsExactly(0);
        assertThat(drops.addedItems()).containsExactly(ItemSnapshot.of("minecraft:stone", 2));
    }

    @Test
    void aChangedStackIsAReplacementAndAnEmptyOneARemoval() {
        DeathDrops drops =
                edit(list -> {
                    list.get(0).setAmount(2);
                    list.get(1).setAmount(0);
                    list.set(2, null);
                    list.add(new ItemStack(Material.AIR));
                    list.add(null);
                });

        assertThat(drops.replacement(0)).isEqualTo(DIAMOND.withCount(2));
        assertThat(removed(drops)).containsExactly(1, 2);
        assertThat(drops.addedItems()).isEmpty();
    }

    @Test
    void anAdditionAndOneStackTwice() {
        DeathDrops drops =
                edit(list -> {
                    list.add(new ItemStack(Material.DIAMOND));
                    list.add(list.get(0));
                });

        assertThat(removed(drops)).isEmpty();
        assertThat(drops.addedItems())
                .containsExactly(ItemSnapshot.of("minecraft:diamond", 1), DIAMOND);
    }

    @Test
    void aMovedStackIsNeitherRemovedNorAdded() {
        DeathDrops drops = edit(java.util.Collections::reverse);

        assertThat(drops.edited()).isFalse();
    }

    @Test
    void anUnreadListIsEmptyAfterTheDispatchAndNeverReadsThePayload() {
        List<List<ItemStack>> kept = new ArrayList<>();
        on(EntityDeathEvent.class, event -> kept.add(event.getDrops()));

        mobDies(DIAMOND);

        assertThat(kept.get(0)).isEmpty();
        assertThat(reads).hasValue(0);
    }

    /** A stack whose type cannot be read. */
    private static ItemStack broken() {
        return new ItemStack(Material.STONE) {
            @Override
            public Material getType() {
                throw new IllegalStateException("broken stack");
            }
        };
    }

    @Test
    void aStackThatCannotBeReadIsSkippedAlone() {
        on(
                EntityDeathEvent.class,
                event -> {
                    event.getDrops().remove(0);
                    event.getDrops().add(broken());
                    event.getDrops().add(new ItemStack(Material.DIAMOND));
                });

        DeathDrops drops = mobDies(DIAMOND, STONE);

        assertThat(removed(drops)).containsExactly(0);
        assertThat(drops.addedItems()).containsExactly(ItemSnapshot.of("minecraft:diamond", 1));
        assertThat(warnings).contains(DeathEvents.UNREADABLE);
    }

    /** The case that lost items: the inventory cleared, the list left, one bad addition. */
    @Test
    void aBadAdditionDoesNotTakeTheListedStacksOfAClearedInventory() {
        List<List<ItemStack>> listed = new ArrayList<>();
        on(
                PlayerDeathEvent.class,
                event -> {
                    event.getEntity().getInventory().clear();
                    event.getDrops().add(broken());
                    event.getItemsToKeep().add(broken());
                    listed.add(event.getDrops());
                });

        PlayerDeath death = playerDies(false, DIAMOND, STONE);

        assertThat(removed(death.drops())).isEmpty();
        assertThat(death.drops().addedItems()).isEmpty();
        assertThat(death.itemsToKeep()).isEmpty();
    }

    @Test
    void thePlayerEventStartsWithTheAnswerOfTheGame() {
        List<Boolean> seen = new ArrayList<>();
        on(PlayerDeathEvent.class, event -> seen.add(event.getKeepInventory()));

        playerDies(true);
        playerDies(false, DIAMOND);

        assertThat(seen).containsExactly(true, false);
    }

    /** ADR-044 section 4a: the whole answer goes to the platform, which gives items a place. */
    @Test
    void theAnswerOfTheEventIsWrittenToTheDeath() {
        on(
                PlayerDeathEvent.class,
                event -> {
                    event.getDrops().remove(0);
                    event.getDrops().add(new ItemStack(Material.STICK, 2));
                    event.setKeepInventory(true);
                    event.getItemsToKeep().add(new ItemStack(Material.STONE, 64));
                    event.getItemsToKeep().add(null);
                });

        PlayerDeath death = playerDies(false, DIAMOND, STONE);

        assertThat(removed(death.drops())).containsExactly(0);
        assertThat(death.drops().addedItems())
                .containsExactly(ItemSnapshot.of("minecraft:stick", 2));
        assertThat(death.keepInventory()).isTrue();
        assertThat(death.itemsToKeep()).containsExactly(STONE);
        assertThat(death.cancelled()).isFalse();
    }

    @Test
    void refusingKeepInventoryUnderTheRuleIsWrittenWithTheAdditions() {
        on(
                PlayerDeathEvent.class,
                event -> {
                    event.setKeepInventory(false);
                    event.getDrops().add(new ItemStack(Material.DIAMOND, 5));
                });

        PlayerDeath death = playerDies(true);

        assertThat(death.keepInventory()).isFalse();
        assertThat(death.drops().addedItems()).containsExactly(DIAMOND);
    }

    @Test
    void aCancelledPlayerDeathWritesOnlyTheCancel() {
        on(
                PlayerDeathEvent.class,
                event -> {
                    event.getDrops().clear();
                    event.setKeepInventory(true);
                    event.setCancelled(true);
                });

        PlayerDeath death = playerDies(false, DIAMOND);

        assertThat(death.cancelled()).isTrue();
        assertThat(death.keepInventory()).isFalse();
        assertThat(death.drops().edited()).isFalse();
    }

    /** A fake player's drops are out of it: a request to keep must not destroy them. */
    @Test
    void aFakePlayerThatAsksToKeepLosesNoDrop() {
        List<Consumer<PlayerDeathEvent>> triggers =
                List.of(
                        event -> event.setKeepInventory(true),
                        event -> event.getItemsToKeep().add(new ItemStack(Material.DIAMOND)),
                        event -> event.setCancelled(true));
        for (Consumer<PlayerDeathEvent> trigger : triggers) {
            on(PlayerDeathEvent.class, EventPriority.LOW, trigger);
            on(PlayerDeathEvent.class, event -> event.getDrops().clear());

            assertThat(fakePlayerDies(DIAMOND, STONE).edited()).isFalse();
            HandlerList.unregisterAll(marker);
        }
        assertThat(warnings).containsOnlyOnce(DeathEvents.KEEP_UNSUPPORTED);
    }

    @Test
    void aCancelledMobDeathDiscardsEveryEdit() {
        on(
                EntityDeathEvent.class,
                event -> {
                    event.getDrops().clear();
                    event.setCancelled(true);
                });

        assertThat(mobDies(DIAMOND).edited()).isFalse();
    }

    @Test
    void theListedStacksEqualTheOnesOfTheInventory() {
        ItemSnapshot named =
                ItemSnapshot.of("minecraft:diamond_sword", 1)
                        .withComponent("minecraft:custom_name", "'\"Sting\"'");
        ItemSnapshot modded = ItemSnapshot.of("mod:shiny_gear", 3);
        List<String> seen = new ArrayList<>();
        on(
                PlayerDeathEvent.class,
                event -> {
                    var inventory = event.getEntity().getInventory();
                    for (int i = 0; i < event.getDrops().size(); i++) {
                        ItemStack listed = event.getDrops().get(i);
                        seen.add(
                                listed.equals(inventory.getItem(i))
                                        + " "
                                        + inventory.getItem(i).equals(listed)
                                        + " "
                                        + inventory.containsAtLeast(listed, listed.getAmount()));
                    }
                });

        PlayerDeath death = playerDies(false, DIAMOND, named, modded);

        assertThat(seen).containsExactly("true true true", "true true true", "true true true");
        assertThat(death.drops().edited()).isFalse();
    }

    /** A grave plugin that does not copy: on Paper its stacks keep their content. */
    @Test
    void stacksTakenFromTheInventoryKeepTheirContentWhenItIsCleared() {
        for (boolean clearInventory : new boolean[] {true, false}) {
            List<ItemStack[]> stored = new ArrayList<>();
            PlayerDeath death = realDeath(false, DIAMOND, STONE);
            on(
                    PlayerDeathEvent.class,
                    event -> {
                        var inventory = event.getEntity().getInventory();
                        stored.add(inventory.getContents());
                        if (clearInventory) {
                            inventory.clear();
                        }
                        event.getDrops().clear();
                    });

            bridge.playerDeath.fire(death);
            // The platform writes the slots after the handlers.
            death.player().inventory().set(0, ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));

            assertThat(stored.get(0)[0].getAmount()).isEqualTo(5);
            assertThat(stored.get(0)[1].getAmount()).isEqualTo(64);
            assertThat(removed(death.drops())).containsExactly(0, 1);
            HandlerList.unregisterAll(marker);
        }
    }

    @Test
    void aStackKeepsItsContentWhenItsSlotIsGivenAnotherOne() {
        List<ItemStack> stored = new ArrayList<>();
        on(
                PlayerDeathEvent.class,
                event -> {
                    var inventory = event.getEntity().getInventory();
                    stored.add(inventory.getItem(0));
                    stored.add(inventory.getItem(1));
                    inventory.setItem(0, new ItemStack(Material.DIRT));
                    event.getEntity().getEquipment().setItem(EquipmentSlot.HAND, null);
                    inventory.removeItem(new ItemStack(Material.STONE, 64));
                });

        PlayerDeath death = playerDies(false, DIAMOND, STONE);

        assertThat(stored).extracting(ItemStack::getAmount).containsExactly(5, 64);
        assertThat(death.drops().edited()).isFalse();
    }

    /** Paper's mirror and its drop are one stack: a change through it changes what falls. */
    @Test
    void aStackChangedThroughTheInventoryChangesItsDrop() {
        on(
                PlayerDeathEvent.class,
                event -> {
                    var inventory = event.getEntity().getInventory();
                    inventory.getItem(0).setAmount(2);
                    inventory.getItem(1).setAmount(0);
                    inventory.removeItem(new ItemStack(Material.STICK, 1));
                });

        PlayerDeath death =
                playerDies(false, DIAMOND, STONE, ItemSnapshot.of("minecraft:stick", 4));

        assertThat(death.drops().replacement(0)).isEqualTo(DIAMOND.withCount(2));
        assertThat(removed(death.drops())).containsExactly(1);
        assertThat(death.drops().replacement(2)).isEqualTo(ItemSnapshot.of("minecraft:stick", 3));
    }

    /** ADR-049 section 5: an emptied or retyped listed stack, with the list never read. */
    @Test
    @SuppressWarnings("deprecation")
    void aStackEmptiedOrRetypedThroughAViewIsNotInTheListThatIsNeverRead() {
        on(
                PlayerDeathEvent.class,
                event -> {
                    var inventory = event.getEntity().getInventory();
                    inventory.getItem(0).setAmount(0);
                    inventory.getItem(1).setType(Material.DIRT);
                });

        PlayerDeath death = playerDies(false, DIAMOND, STONE);

        assertThat(removed(death.drops())).containsExactly(0);
        assertThat(death.drops().replacement(1)).isEqualTo(ItemSnapshot.of("minecraft:dirt", 64));
        assertThat(death.drops().addedItems()).isEmpty();
    }

    /** The list read afterwards shows the same objects. */
    @Test
    @SuppressWarnings("deprecation")
    void theListReadAfterAChangeThroughAViewShowsIt() {
        List<String> seen = new ArrayList<>();
        on(
                PlayerDeathEvent.class,
                event -> {
                    var inventory = event.getEntity().getInventory();
                    inventory.getItem(0).setAmount(0);
                    inventory.getItem(1).setType(Material.DIRT);
                    event.getDrops().forEach(s -> seen.add(s.getType() + " " + s.getAmount()));
                });

        PlayerDeath death = playerDies(false, DIAMOND, STONE);

        assertThat(seen).containsExactly("AIR 0", "DIRT 64");
        assertThat(removed(death.drops())).containsExactly(0);
        assertThat(death.drops().replacement(1)).isEqualTo(ItemSnapshot.of("minecraft:dirt", 64));
    }

    /**
     * Stored stacks are private once the event is over, also when the inventory was never cleared
     * and the game then changes the objects, as a pickup of the dropped items does.
     */
    @Test
    void storedStacksAreDetachedFromTheObjectsWhenTheEventEnds() {
        for (boolean cancel : new boolean[] {false, true}) {
            List<ItemStack> stored = new ArrayList<>();
            PlayerDeath death = realDeath(false, DIAMOND, STONE);
            on(
                    PlayerDeathEvent.class,
                    event -> {
                        stored.add(event.getEntity().getInventory().getContents()[0]);
                        stored.add(event.getDrops().get(1));
                        event.setCancelled(cancel);
                    });
            var slots = ((FakeItems.FakeInventory) death.player().inventory()).slots();
            FakeStack first = slots.object(0);
            FakeStack second = slots.object(1);

            bridge.playerDeath.fire(death);
            first.count(0);
            second.count(0);

            assertThat(stored).extracting(ItemStack::getAmount).containsExactly(5, 64);
            HandlerList.unregisterAll(marker);
        }
    }

    @Test
    void aListenerThatTouchesNoStackCopiesNoneOfThem() {
        on(PlayerDeathEvent.class, event -> event.setKeepInventory(false));

        PlayerDeath death = playerDies(false, DIAMOND, STONE);

        assertThat(reads).hasValue(0);
        assertThat(death.drops().edited()).isFalse();
    }

    @Test
    void bothDeathHooksFollowTheListeners() {
        assertThat(bridge.entityDeath.hasSubscribers()).isFalse();
        assertThat(bridge.playerDeath.hasSubscribers()).isFalse();

        on(PlayerDeathEvent.class, event -> {});
        assertThat(bridge.entityDeath.hasSubscribers()).isTrue();
        assertThat(bridge.playerDeath.hasSubscribers()).isTrue();

        HandlerList.unregisterAll(marker);
        binding.reconcileHooks();
        assertThat(bridge.entityDeath.hasSubscribers()).isFalse();
        assertThat(bridge.playerDeath.hasSubscribers()).isFalse();
    }

    @Test
    void aListOf100DropsKeepsItsIdentities() {
        ItemSnapshot[] many = new ItemSnapshot[100];
        java.util.Arrays.fill(many, STONE);
        on(EntityDeathEvent.class, event -> event.getDrops().remove(70));

        assertThat(removed(mobDies(many))).containsExactly(70);
    }
}
