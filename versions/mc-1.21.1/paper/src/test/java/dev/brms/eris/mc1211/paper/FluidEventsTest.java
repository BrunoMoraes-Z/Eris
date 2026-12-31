// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockFlow;
import dev.brms.eris.bridge.BlockForm;
import dev.brms.eris.bridge.BlockPlace;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.PlayerBucket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The fluid and bucket events of ADR-039 over a fake bridge: arguments, cancels, laziness. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FluidEventsTest {

    private static final String WORLD = "minecraft:overworld";
    private static final BlockCoord AT = new BlockCoord(3, 63, 4);
    private static final BlockCoord CLICKED = new BlockCoord(3, 62, 4);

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
            Class<E> type, EventPriority priority, java.util.function.Consumer<E> handler) {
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
                        plugin);
    }

    private <E extends Event> List<E> record(Class<E> type) {
        List<E> seen = new ArrayList<>();
        on(type, EventPriority.MONITOR, seen::add);
        return seen;
    }

    private FakeBridge.FakePlayer player() {
        FakeBridge.FakePlayer player = new FakeBridge.FakePlayer("Probe");
        player.game = bridge;
        bridge.online.add(player);
        return player;
    }

    private PlayerBucket bucket(
            PlayerBucket.Kind kind, String inHand, String result, boolean offHand) {
        return new PlayerBucket(
                player(), kind, WORLD, AT, CLICKED, BlockSide.UP, inHand, result, offHand);
    }

    private static void at(Block block, BlockCoord coord) {
        assertThat(List.of(block.getX(), block.getY(), block.getZ()))
                .containsExactly(coord.x(), coord.y(), coord.z());
    }

    @Test
    void flowCarriesTheSourceAndTheFaceOfEveryDirection() {
        List<BlockFromToEvent> seen = record(BlockFromToEvent.class);

        for (BlockSide side : BlockSide.values()) {
            bridge.blocks.flowHook.fire(new BlockFlow(WORLD, AT, side));
        }

        assertThat(seen)
                .extracting(BlockFromToEvent::getFace)
                .containsExactly(
                        BlockFace.DOWN,
                        BlockFace.UP,
                        BlockFace.NORTH,
                        BlockFace.SOUTH,
                        BlockFace.WEST,
                        BlockFace.EAST);
        at(seen.get(0).getBlock(), AT);
        at(seen.get(0).getToBlock(), new BlockCoord(3, 62, 4));
    }

    @Test
    void aCancelledFlowReachesThePayload() {
        on(BlockFromToEvent.class, EventPriority.NORMAL, e -> e.setCancelled(true));
        BlockFlow hook = new BlockFlow(WORLD, AT, BlockSide.EAST);

        bridge.blocks.flowHook.fire(hook);

        assertThat(hook.cancelled()).isTrue();
    }

    private static BlockForm form(AtomicInteger reads) {
        return new BlockForm(
                WORLD,
                AT,
                () -> {
                    reads.incrementAndGet();
                    return "minecraft:stone";
                });
    }

    @Test
    void formBuildsNoStateUnlessAListenerReadsIt() {
        AtomicInteger reads = new AtomicInteger();
        List<BlockFormEvent> seen = record(BlockFormEvent.class);
        BlockForm hook = form(reads);

        bridge.blocks.formHook.fire(hook);

        at(seen.get(0).getBlock(), AT);
        assertThat(seen.get(0).getEventName()).isEqualTo("BlockFormEvent");
        assertThat(reads).hasValue(0);
        assertThat(hook.edited()).isFalse();
    }

    @Test
    void aReadFormStateIsNotAnEditAndAChangedOneTravelsBack() {
        on(
                BlockFormEvent.class,
                EventPriority.NORMAL,
                e -> assertThat(e.getNewState().getType()).isEqualTo(Material.STONE));
        BlockForm read = form(new AtomicInteger());
        bridge.blocks.formHook.fire(read);
        assertThat(read.edited()).isFalse();

        on(BlockFormEvent.class, EventPriority.HIGH, e -> e.getNewState().setType(Material.DIRT));
        BlockForm changed = form(new AtomicInteger());
        bridge.blocks.formHook.fire(changed);

        assertThat(changed.edited()).isTrue();
        assertThat(changed.newState()).isEqualTo("minecraft:dirt");
        assertThat(changed.cancelled()).isFalse();
    }

    @Test
    void aCancelledFormWritesNoState() {
        on(
                BlockFormEvent.class,
                EventPriority.NORMAL,
                e -> {
                    e.getNewState().setType(Material.DIRT);
                    e.setCancelled(true);
                });
        BlockForm hook = form(new AtomicInteger());

        bridge.blocks.formHook.fire(hook);

        assertThat(hook.cancelled()).isTrue();
        assertThat(hook.edited()).isFalse();
    }

    @Test
    void bucketEventsCarryPapersArguments() {
        List<PlayerBucketEmptyEvent> empties = record(PlayerBucketEmptyEvent.class);
        List<PlayerBucketFillEvent> fills = record(PlayerBucketFillEvent.class);

        bridge.bucket.fire(
                bucket(
                        PlayerBucket.Kind.EMPTY,
                        "minecraft:water_bucket",
                        "minecraft:bucket",
                        false));
        bridge.bucket.fire(
                bucket(PlayerBucket.Kind.FILL, "minecraft:bucket", "minecraft:lava_bucket", true));

        PlayerBucketEmptyEvent empty = empties.get(0);
        assertThat(empty.getEventName()).isEqualTo("PlayerBucketEmptyEvent");
        assertThat(empty.getPlayer().getName()).isEqualTo("Probe");
        at(empty.getBlock(), AT);
        at(empty.getBlockClicked(), CLICKED);
        assertThat(empty.getBlockFace()).isEqualTo(BlockFace.UP);
        assertThat(empty.getBucket()).isEqualTo(Material.WATER_BUCKET);
        assertThat(empty.getItemStack().getType()).isEqualTo(Material.BUCKET);
        assertThat(empty.getItemStack().getAmount()).isEqualTo(1);
        assertThat(empty.getHand()).isEqualTo(EquipmentSlot.HAND);
        PlayerBucketFillEvent fill = fills.get(0);
        assertThat(fill.getEventName()).isEqualTo("PlayerBucketFillEvent");
        assertThat(fill.getBucket()).isEqualTo(Material.BUCKET);
        assertThat(fill.getItemStack().getType()).isEqualTo(Material.LAVA_BUCKET);
        assertThat(fill.getHand()).isEqualTo(EquipmentSlot.OFF_HAND);
        assertThat(empties).hasSize(1);
        assertThat(fills).hasSize(1);
    }

    @Test
    void aPowderSnowScoopNamesTheContentsAsTheClickedBlockOnly() {
        List<PlayerBucketFillEvent> fills = record(PlayerBucketFillEvent.class);
        Block cauldron =
                Bukkit.getWorlds().get(0).getBlockAt(CLICKED.x(), CLICKED.y(), CLICKED.z());
        Material before = cauldron.getType();
        cauldron.setType(Material.POWDER_SNOW_CAULDRON, false);
        List<Material> types = new ArrayList<>();
        List<Boolean> solid = new ArrayList<>();
        on(
                PlayerBucketFillEvent.class,
                EventPriority.NORMAL,
                e -> {
                    types.add(e.getBlockClicked().getType());
                    solid.add(e.getBlockClicked().getType().isSolid());
                });
        try {
            bridge.bucket.fire(
                    new PlayerBucket(
                            player(),
                            PlayerBucket.Kind.FILL,
                            WORLD,
                            CLICKED,
                            CLICKED,
                            BlockSide.UP,
                            "minecraft:bucket",
                            "minecraft:powder_snow_bucket",
                            false));

            Block clicked = fills.get(0).getBlockClicked();
            // GriefPrevention refuses a fill only when the clicked block is not solid.
            assertThat(types).containsExactly(Material.POWDER_SNOW);
            assertThat(solid).containsExactly(false);
            // A plugin that keeps the block reads what is there.
            assertThat(clicked.getType()).isEqualTo(Material.POWDER_SNOW_CAULDRON);
            assertThat(clicked).isEqualTo(cauldron);
            assertThat(clicked.getBlockData().getMaterial())
                    .isEqualTo(Material.POWDER_SNOW_CAULDRON);
            assertThat(clicked.getState().getType()).isEqualTo(Material.POWDER_SNOW_CAULDRON);
            assertThat(fills.get(0).getBlock().getType()).isEqualTo(Material.POWDER_SNOW_CAULDRON);
            assertThat(cauldron.getType()).isEqualTo(Material.POWDER_SNOW_CAULDRON);
        } finally {
            cauldron.setType(before, false);
        }
    }

    @Test
    void insideAScoopHandlerTheStateUpdatesAndAChangedBlockReadsAsItIs() {
        Block cauldron =
                Bukkit.getWorlds().get(0).getBlockAt(CLICKED.x(), CLICKED.y(), CLICKED.z());
        Material before = cauldron.getType();
        cauldron.setType(Material.POWDER_SNOW_CAULDRON, false);
        List<Boolean> updated = new ArrayList<>();
        List<Material> types = new ArrayList<>();
        on(
                PlayerBucketFillEvent.class,
                EventPriority.NORMAL,
                e -> {
                    Block clicked = e.getBlockClicked();
                    updated.add(clicked.getState().update());
                    types.add(clicked.getType());
                    clicked.setType(Material.STONE, false);
                    types.add(clicked.getType());
                });
        try {
            bridge.bucket.fire(
                    new PlayerBucket(
                            player(),
                            PlayerBucket.Kind.FILL,
                            WORLD,
                            CLICKED,
                            CLICKED,
                            BlockSide.UP,
                            "minecraft:bucket",
                            "minecraft:powder_snow_bucket",
                            false));

            assertThat(updated).containsExactly(true);
            assertThat(types).containsExactly(Material.POWDER_SNOW, Material.STONE);
        } finally {
            cauldron.setType(before, false);
        }
    }

    @Test
    void aPowderSnowPourNamesNoSideAndOtherPoursTheClickedOne() {
        List<PlayerBucketEmptyEvent> seen = record(PlayerBucketEmptyEvent.class);

        for (String held : List.of("minecraft:powder_snow_bucket", "minecraft:water_bucket")) {
            PlayerBucket hook =
                    new PlayerBucket(
                            player(),
                            PlayerBucket.Kind.EMPTY,
                            WORLD,
                            CLICKED,
                            CLICKED,
                            BlockSide.WEST,
                            held,
                            "minecraft:bucket",
                            false);
            bridge.bucket.fire(hook);
            assertThat(hook.face()).isEqualTo(BlockSide.WEST);
        }

        assertThat(seen)
                .extracting(PlayerBucketEmptyEvent::getBlockFace)
                .containsExactly(BlockFace.SELF, BlockFace.WEST);
        at(seen.get(0).getBlockClicked().getRelative(seen.get(0).getBlockFace()), CLICKED);
    }

    @Test
    void aPourIntoAPowderSnowCauldronNamesNoSideAndOneBesideItTheClickedOne() {
        Block cauldron =
                Bukkit.getWorlds().get(0).getBlockAt(CLICKED.x(), CLICKED.y(), CLICKED.z());
        Material before = cauldron.getType();
        cauldron.setType(Material.POWDER_SNOW_CAULDRON, false);
        List<PlayerBucketEmptyEvent> seen = record(PlayerBucketEmptyEvent.class);
        BlockCoord beside = new BlockCoord(CLICKED.x() - 1, CLICKED.y(), CLICKED.z());
        try {
            for (BlockCoord into : List.of(CLICKED, beside)) {
                bridge.bucket.fire(
                        new PlayerBucket(
                                player(),
                                PlayerBucket.Kind.EMPTY,
                                WORLD,
                                into,
                                CLICKED,
                                BlockSide.WEST,
                                "minecraft:water_bucket",
                                "minecraft:bucket",
                                false));
            }

            assertThat(seen)
                    .extracting(PlayerBucketEmptyEvent::getBlockFace)
                    .containsExactly(BlockFace.SELF, BlockFace.WEST);
        } finally {
            cauldron.setType(before, false);
        }
    }

    @Test
    void aPickupThatGivesNothingHasAnEmptyItem() {
        List<PlayerBucketFillEvent> fills = record(PlayerBucketFillEvent.class);

        bridge.bucket.fire(
                bucket(PlayerBucket.Kind.FILL, "minecraft:bucket", "minecraft:air", false));

        assertThat(fills.get(0).getItemStack().getType()).isEqualTo(Material.AIR);
    }

    @Test
    void aCancelledBucketReachesThePayload() {
        on(PlayerBucketEmptyEvent.class, EventPriority.NORMAL, e -> e.setCancelled(true));
        PlayerBucket hook =
                bucket(
                        PlayerBucket.Kind.EMPTY,
                        "minecraft:water_bucket",
                        "minecraft:bucket",
                        false);

        bridge.bucket.fire(hook);

        assertThat(hook.cancelled()).isTrue();
    }

    @Test
    void replacingTheItemIsWarnedOnceAndReadingItIsNot() {
        List<String> warnings = new ArrayList<>();
        Handler handler =
                new Handler() {
                    @Override
                    public void publish(LogRecord record) {
                        if (record.getMessage().contains("item of a bucket event")) {
                            warnings.add(record.getMessage());
                        }
                    }

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                };
        Bukkit.getLogger().addHandler(handler);
        try {
            on(
                    PlayerBucketEmptyEvent.class,
                    EventPriority.NORMAL,
                    e -> e.setItemStack(e.getItemStack().clone()));
            bridge.bucket.fire(
                    bucket(
                            PlayerBucket.Kind.EMPTY,
                            "minecraft:water_bucket",
                            "minecraft:bucket",
                            false));
            assertThat(warnings).as("the same item set again").isEmpty();

            on(
                    PlayerBucketEmptyEvent.class,
                    EventPriority.HIGH,
                    e -> e.setItemStack(new ItemStack(Material.DIAMOND)));
            for (int i = 0; i < 3; i++) {
                bridge.bucket.fire(
                        bucket(
                                PlayerBucket.Kind.EMPTY,
                                "minecraft:water_bucket",
                                "minecraft:bucket",
                                false));
            }
            assertThat(warnings).hasSize(1);
        } finally {
            Bukkit.getLogger().removeHandler(handler);
        }
    }

    @Test
    void powderSnowAndWaterPlantsArePlacedAgainstThemselvesAsOnPaper() {
        List<BlockPlaceEvent> seen = record(BlockPlaceEvent.class);
        FakeBridge.FakePlayer player = player();

        for (String item :
                List.of(
                        "minecraft:powder_snow_bucket",
                        "minecraft:lily_pad",
                        "minecraft:frogspawn",
                        "minecraft:stone")) {
            bridge.blocks.placeHook.fire(
                    new BlockPlace(
                            player,
                            WORLD,
                            AT.x(),
                            AT.y(),
                            AT.z(),
                            "minecraft:stone",
                            "minecraft:air",
                            CLICKED.x(),
                            CLICKED.y(),
                            CLICKED.z(),
                            ItemSnapshot.of(item, 1),
                            false));
        }

        for (BlockPlaceEvent event : seen.subList(0, 3)) {
            at(event.getBlockAgainst(), AT);
        }
        at(seen.get(3).getBlockAgainst(), CLICKED);
    }

    @Test
    void protectionPluginsSeeWaterloggedDataAndTheItemOfABlockType() {
        var slab = Bukkit.createBlockData("minecraft:oak_slab[waterlogged=true]");

        assertThat(slab).isInstanceOf(Waterlogged.class);
        assertThat(((Waterlogged) slab).isWaterlogged()).isTrue();
        Waterlogged copy = (Waterlogged) slab.clone();
        copy.setWaterlogged(false);
        assertThat(((Waterlogged) slab).isWaterlogged()).isTrue();
        assertThat(copy.getAsString()).contains("waterlogged=false");
        assertThat(Bukkit.createBlockData(Material.STONE)).isNotInstanceOf(Waterlogged.class);
        assertThat(Registry.BLOCK.get(NamespacedKey.minecraft("stone")).getItemType().getKey())
                .isEqualTo(NamespacedKey.minecraft("stone"));
    }

    /** The binding's share of ADR-039 section 9 (400 B per event with an empty handler). */
    @Test
    void flowAndFormWithAnEmptyListenerStayWithinTheAllocationBudget() {
        on(BlockFromToEvent.class, EventPriority.NORMAL, e -> {});
        on(BlockFormEvent.class, EventPriority.NORMAL, e -> {});
        var threads =
                (com.sun.management.ThreadMXBean)
                        java.lang.management.ManagementFactory.getThreadMXBean();
        BlockFlow flow = new BlockFlow(WORLD, AT, BlockSide.NORTH);
        BlockForm form = form(new AtomicInteger());
        Runnable[] fires = {
            () -> bridge.blocks.flowHook.fire(flow), () -> bridge.blocks.formHook.fire(form)
        };
        long[] bytes = new long[2];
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
                "fluid events, bytes per event (flow, form): " + java.util.Arrays.toString(bytes));

        for (long perEvent : bytes) {
            assertThat(perEvent).isLessThanOrEqualTo(400);
        }
    }
}
