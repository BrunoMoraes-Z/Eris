// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.BlockBurn;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockIgnite;
import dev.brms.eris.bridge.BlockSpread;
import dev.brms.eris.bridge.LocationRecord;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The fire events of ADR-039 over a fake bridge: arguments, cancels, subscriptions, laziness. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FireEventsTest {

    private static final String WORLD = "minecraft:overworld";
    private static final BlockCoord AT = new BlockCoord(3, 63, 4);
    private static final BlockCoord FROM = new BlockCoord(2, 63, 4);

    private final FakeBridge bridge = new FakeBridge();
    private final Listener marker = new Listener() {};
    private PaperBinding binding;
    private Plugin plugin;
    private int generation;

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

    /** One binding per JVM, and listeners cannot be removed: older tests' handlers go quiet. */
    @AfterEach
    void forgetListeners() {
        generation++;
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private <E extends Event> void on(
            Class<E> type,
            EventPriority priority,
            boolean ignoreCancelled,
            java.util.function.Consumer<E> handler) {
        int registeredIn = generation;
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        marker,
                        priority,
                        (listener, event) -> {
                            if (registeredIn == generation && type.isInstance(event)) {
                                handler.accept(type.cast(event));
                            }
                        },
                        plugin,
                        ignoreCancelled);
    }

    private <E extends Event> List<E> record(Class<E> type) {
        List<E> seen = new ArrayList<>();
        on(type, EventPriority.MONITOR, false, seen::add);
        return seen;
    }

    private static BlockIgnite ignite(
            BlockIgnite.Cause cause,
            Optional<BlockCoord> source,
            Optional<dev.brms.eris.bridge.EntityBridge> entity) {
        return new BlockIgnite(WORLD, AT, cause, source, entity);
    }

    private static BlockSpread spread(AtomicInteger reads) {
        return new BlockSpread(
                WORLD,
                AT,
                FROM,
                () -> {
                    reads.incrementAndGet();
                    return "minecraft:fire[age=0]";
                });
    }

    private static void at(Block block, BlockCoord coord) {
        assertThat(List.of(block.getX(), block.getY(), block.getZ()))
                .containsExactly(coord.x(), coord.y(), coord.z());
    }

    @Test
    void igniteCarriesPapersCauseBlocksAndEntity() {
        List<BlockIgniteEvent> seen = record(BlockIgniteEvent.class);
        FakeBridge.FakePlayer player = new FakeBridge.FakePlayer("Probe");
        bridge.online.add(player);
        var bolt =
                new FakeWorlds.FakeEntity(
                        bridge,
                        "minecraft:lightning_bolt",
                        new LocationRecord(WORLD, 3, 63, 4, 0, 0));

        bridge.blocks.igniteHook.fire(
                ignite(BlockIgnite.Cause.SPREAD, Optional.of(FROM), Optional.empty()));
        bridge.blocks.igniteHook.fire(
                ignite(BlockIgnite.Cause.FLINT_AND_STEEL, Optional.empty(), Optional.of(player)));
        bridge.blocks.igniteHook.fire(
                ignite(BlockIgnite.Cause.LIGHTNING, Optional.empty(), Optional.of(bolt)));
        bridge.blocks.igniteHook.fire(
                ignite(BlockIgnite.Cause.EXPLOSION, Optional.empty(), Optional.empty()));

        assertThat(seen)
                .extracting(e -> e.getCause().name())
                .containsExactly("SPREAD", "FLINT_AND_STEEL", "LIGHTNING", "EXPLOSION");
        at(seen.get(0).getBlock(), AT);
        at(seen.get(0).getIgnitingBlock(), FROM);
        assertThat(seen.get(0).getIgnitingEntity()).isNull();
        assertThat(seen.get(1).getPlayer())
                .isNotNull()
                .extracting(Player::getName)
                .isEqualTo("Probe");
        assertThat(seen.get(1).getIgnitingBlock()).isNull();
        assertThat(seen.get(2).getIgnitingEntity())
                .isInstanceOf(org.bukkit.entity.LightningStrike.class);
        assertThat(seen.get(2).getPlayer()).isNull();
        assertThat(seen.get(3).getIgnitingEntity()).isNull();
        assertThat(seen.get(3).getIgnitingBlock()).isNull();
    }

    @Test
    void everyBridgeCauseHasABukkitCause() {
        List<BlockIgniteEvent> seen = record(BlockIgniteEvent.class);

        for (BlockIgnite.Cause cause : BlockIgnite.Cause.values()) {
            bridge.blocks.igniteHook.fire(ignite(cause, Optional.empty(), Optional.empty()));
        }

        assertThat(seen)
                .extracting(e -> e.getCause().name())
                .containsExactlyElementsOf(
                        java.util.Arrays.stream(BlockIgnite.Cause.values())
                                .map(Enum::name)
                                .toList());
    }

    @Test
    void burnCarriesTheBlockAndTheFireAndCancels() {
        List<BlockBurnEvent> seen = record(BlockBurnEvent.class);
        on(BlockBurnEvent.class, EventPriority.NORMAL, false, e -> e.setCancelled(true));
        BlockBurn burn = new BlockBurn(WORLD, AT, FROM);

        bridge.blocks.burnHook.fire(burn);

        at(seen.get(0).getBlock(), AT);
        at(seen.get(0).getIgnitingBlock(), FROM);
        assertThat(burn.cancelled()).isTrue();
    }

    @Test
    void aCancelReachesThePayloadAndIgnoreCancelledIsHonoured() {
        AtomicInteger skipped = new AtomicInteger();
        AtomicInteger heard = new AtomicInteger();
        on(BlockIgniteEvent.class, EventPriority.LOW, false, e -> e.setCancelled(true));
        on(BlockIgniteEvent.class, EventPriority.HIGH, true, e -> skipped.incrementAndGet());
        on(BlockIgniteEvent.class, EventPriority.HIGH, false, e -> heard.incrementAndGet());
        BlockIgnite hook = ignite(BlockIgnite.Cause.LAVA, Optional.of(FROM), Optional.empty());

        bridge.blocks.igniteHook.fire(hook);

        assertThat(hook.cancelled()).isTrue();
        assertThat(skipped).hasValue(0);
        assertThat(heard).hasValue(1);
    }

    @Test
    void aThrowingListenerDoesNotStopTheOthersOrTheGame() {
        AtomicInteger after = new AtomicInteger();
        on(
                BlockIgniteEvent.class,
                EventPriority.LOW,
                false,
                e -> {
                    throw new IllegalStateException("broken plugin");
                });
        on(BlockIgniteEvent.class, EventPriority.HIGH, false, e -> after.incrementAndGet());
        BlockIgnite hook = ignite(BlockIgnite.Cause.SPREAD, Optional.of(FROM), Optional.empty());

        bridge.blocks.igniteHook.fire(hook);

        assertThat(after).hasValue(1);
        assertThat(hook.cancelled()).isFalse();
    }

    @Test
    void spreadBuildsNoStateUnlessAListenerReadsIt() {
        AtomicInteger reads = new AtomicInteger();
        List<BlockSpreadEvent> seen = record(BlockSpreadEvent.class);
        BlockSpread hook = spread(reads);

        bridge.blocks.spreadHook.fire(hook);

        at(seen.get(0).getBlock(), AT);
        at(seen.get(0).getSource(), FROM);
        assertThat(seen.get(0).getEventName()).isEqualTo("BlockSpreadEvent");
        assertThat(reads).hasValue(0);
        assertThat(hook.edited()).isFalse();
    }

    @Test
    void aSpreadStateThatWasOnlyReadIsNotAnEdit() {
        on(
                BlockSpreadEvent.class,
                EventPriority.NORMAL,
                false,
                e -> {
                    assertThat(e.getNewState().getType()).isEqualTo(Material.FIRE);
                    assertThat(e.getNewState()).isSameAs(e.getNewState());
                    // Paper hands out a copy: changing it alone changes nothing.
                    ((ErisBlockData) e.getNewState().getBlockData()).setProperty("age", "7");
                });
        BlockSpread hook = spread(new AtomicInteger());

        bridge.blocks.spreadHook.fire(hook);

        assertThat(hook.edited()).isFalse();
    }

    @Test
    void aChangedSpreadStateTravelsBack() {
        on(
                BlockSpreadEvent.class,
                EventPriority.NORMAL,
                false,
                e -> e.getNewState().setType(Material.STONE));
        BlockSpread hook = spread(new AtomicInteger());

        bridge.blocks.spreadHook.fire(hook);

        assertThat(hook.edited()).isTrue();
        assertThat(hook.newState()).isEqualTo("minecraft:stone");
        assertThat(hook.cancelled()).isFalse();
    }

    @Test
    void aSpreadPropertySetThroughBlockDataTravelsBack() {
        on(
                BlockSpreadEvent.class,
                EventPriority.NORMAL,
                false,
                e -> {
                    var data = (ErisBlockData) e.getNewState().getBlockData();
                    data.setProperty("age", "7");
                    e.getNewState().setBlockData(data);
                });
        BlockSpread hook = spread(new AtomicInteger());

        bridge.blocks.spreadHook.fire(hook);

        assertThat(hook.newState()).isEqualTo("minecraft:fire[age=7]");
    }

    @Test
    void aCancelledSpreadWritesNoState() {
        on(
                BlockSpreadEvent.class,
                EventPriority.NORMAL,
                false,
                e -> {
                    e.getNewState().setType(Material.STONE);
                    e.setCancelled(true);
                });
        BlockSpread hook = spread(new AtomicInteger());

        bridge.blocks.spreadHook.fire(hook);

        assertThat(hook.cancelled()).isTrue();
        assertThat(hook.edited()).isFalse();
    }

    /**
     * The binding's share of ADR-039 section 9 (400 B per event with an empty handler). The fake
     * world answers without the game, so this measures what the binding itself allocates.
     */
    @Test
    void anEventWithAnEmptyListenerStaysWithinTheAllocationBudget() {
        on(BlockIgniteEvent.class, EventPriority.NORMAL, false, e -> {});
        on(BlockBurnEvent.class, EventPriority.NORMAL, false, e -> {});
        on(BlockSpreadEvent.class, EventPriority.NORMAL, false, e -> {});
        var threads =
                (com.sun.management.ThreadMXBean)
                        java.lang.management.ManagementFactory.getThreadMXBean();
        BlockIgnite ignite = ignite(BlockIgnite.Cause.SPREAD, Optional.of(FROM), Optional.empty());
        BlockBurn burn = new BlockBurn(WORLD, AT, FROM);
        BlockSpread spread = spread(new AtomicInteger());
        long[] bytes = new long[3];
        Runnable[] fires = {
            () -> bridge.blocks.igniteHook.fire(ignite),
            () -> bridge.blocks.burnHook.fire(burn),
            () -> bridge.blocks.spreadHook.fire(spread)
        };
        for (int round = 0; round < 2; round++) {
            for (int kind = 0; kind < fires.length; kind++) {
                long before = threads.getCurrentThreadAllocatedBytes();
                for (int i = 0; i < 100_000; i++) {
                    fires[kind].run();
                }
                bytes[kind] = (threads.getCurrentThreadAllocatedBytes() - before) / 100_000;
            }
        }
        System.out.println(
                "fire events, bytes per event (ignite, burn, spread): "
                        + java.util.Arrays.toString(bytes));

        for (long perEvent : bytes) {
            assertThat(perEvent).isLessThanOrEqualTo(400);
        }
    }
}
