// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.DeathDrops;
import dev.brms.eris.bridge.EntityDeath;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.LocationRecord;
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
                new EntityDeath(zombie(), "minecraft:fall", Optional.empty(), drops, false));
        return drops;
    }

    private DeathDrops playerDies(boolean keeps, ItemSnapshot... stacks) {
        DeathDrops drops = drops(stacks);
        var player = new FakeBridge.FakePlayer("Probe");
        player.game = bridge;
        bridge.entityDeath.fire(
                new EntityDeath(player, "minecraft:fall", Optional.empty(), drops, keeps));
        return drops;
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

    @Test
    void aStackThatCannotBeReadLeavesEveryDropAsItWas() {
        on(
                EntityDeathEvent.class,
                event -> {
                    event.getDrops().remove(0);
                    event.getDrops()
                            .add(
                                    new ItemStack(Material.STONE) {
                                        @Override
                                        public Material getType() {
                                            throw new IllegalStateException("broken stack");
                                        }
                                    });
                });
        DeathDrops drops = drops(DIAMOND, STONE);

        assertThatThrownBy(() ->
                        bridge.entityDeath.fire(
                                new EntityDeath(
                                        zombie(),
                                        "minecraft:fall",
                                        Optional.empty(),
                                        drops,
                                        false)))
                .hasMessage("broken stack");
        assertThat(drops.edited()).isFalse();
    }

    @Test
    void thePlayerEventStartsWithTheAnswerOfTheGame() {
        List<Boolean> seen = new ArrayList<>();
        on(PlayerDeathEvent.class, event -> seen.add(event.getKeepInventory()));

        playerDies(true);
        playerDies(false);

        assertThat(seen).containsExactly(true, false);
    }

    /** ADR-044, the item-loss rule: hard acceptance criterion. */
    @Test
    void eachRequestToKeepItemsDiscardsEveryEdit() {
        List<Consumer<PlayerDeathEvent>> triggers =
                List.of(
                        event -> event.setKeepInventory(true),
                        event -> event.getItemsToKeep().add(new ItemStack(Material.DIAMOND)),
                        event -> event.setCancelled(true));
        for (Consumer<PlayerDeathEvent> trigger : triggers) {
            on(PlayerDeathEvent.class, EventPriority.LOW, trigger);
            // The edits come from another listener, after the request.
            on(
                    PlayerDeathEvent.class,
                    event -> {
                        event.getDrops().clear();
                        event.getDrops().add(new ItemStack(Material.STONE));
                    });

            DeathDrops drops = playerDies(false, DIAMOND, STONE);

            assertThat(drops.edited()).isFalse();
            HandlerList.unregisterAll(marker);
        }
        assertThat(warnings).containsOnlyOnce(DeathEvents.KEEP_UNSUPPORTED);
    }

    @Test
    void refusingKeepInventoryUnderTheRuleDiscardsTheAdditions() {
        on(
                PlayerDeathEvent.class,
                event -> {
                    event.setKeepInventory(false);
                    event.getDrops().add(new ItemStack(Material.DIAMOND, 5));
                });

        assertThat(playerDies(true).edited()).isFalse();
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
    void aKeepThatIsTakenBackIsNoRequest() {
        on(PlayerDeathEvent.class, EventPriority.LOW, event -> event.setKeepInventory(true));
        on(PlayerDeathEvent.class, event -> event.setKeepInventory(false));
        on(PlayerDeathEvent.class, EventPriority.HIGH, event -> event.getDrops().clear());

        assertThat(removed(playerDies(false, DIAMOND))).containsExactly(0);
    }

    @Test
    void aListOf100DropsKeepsItsIdentities() {
        ItemSnapshot[] many = new ItemSnapshot[100];
        java.util.Arrays.fill(many, STONE);
        on(EntityDeathEvent.class, event -> event.getDrops().remove(70));

        assertThat(removed(mobDies(many))).containsExactly(70);
    }
}
