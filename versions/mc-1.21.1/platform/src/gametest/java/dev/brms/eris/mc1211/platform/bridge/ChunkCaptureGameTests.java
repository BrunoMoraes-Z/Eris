// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.bridge.ChunkCapture;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.TestModBlocks;
import dev.brms.eris.mc1211.platform.mixin.BiomeAccess;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.visitors.CollectFields;
import net.minecraft.nbt.visitors.FieldSelector;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.commands.FillBiomeCommand;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of ADR-022 Amendment E: the chunk capture, the stored biome and the pending loot of
 * containers. Chunks are picked at random far from the test area, because the world directory
 * outlives a run.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ChunkCaptureGameTests {

    private static final String OVERWORLD = "minecraft:overworld";
    private static final ResourceKey<Biome> MOD_BIOME =
            ResourceKey.create(
                    Registries.BIOME, ResourceLocation.fromNamespaceAndPath("erismod", "glow"));

    private static final TicketType<ChunkPos> HOLD =
            TicketType.create(
                    "eris_test_hold", java.util.Comparator.comparingLong(ChunkPos::toLong));

    private ChunkCaptureGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static McWorld overworld(GameTestHelper helper) {
        return (McWorld) bridge(helper).worlds().byKey(OVERWORLD).orElseThrow();
    }

    private static ChunkPos farChunk() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return new ChunkPos(random.nextInt(2_000, 500_000), random.nextInt(2_000, 500_000));
    }

    /** A generated chunk that stays loaded until {@code setChunkForced(..., false)}. */
    private static ChunkPos forcedChunk(GameTestHelper helper) {
        ChunkPos pos = farChunk();
        helper.getLevel().getChunk(pos.x, pos.z);
        helper.getLevel().setChunkForced(pos.x, pos.z, true);
        return pos;
    }

    private static void release(GameTestHelper helper, ChunkPos pos) {
        helper.getLevel().setChunkForced(pos.x, pos.z, false);
    }

    private static ChunkBridge view(GameTestHelper helper, ChunkPos pos) {
        return new McChunk(bridge(helper), overworld(helper), pos.x, pos.z);
    }

    private static BlockPos at(ChunkPos chunk, int x, int y, int z) {
        return new BlockPos(chunk.getMinBlockX() + x, y, chunk.getMinBlockZ() + z);
    }

    private static void set(GameTestHelper helper, BlockPos pos, BlockState state) {
        helper.getLevel().setBlock(pos, state, 2);
    }

    private static Holder<Biome> modBiome(GameTestHelper helper) {
        return helper.getLevel()
                .registryAccess()
                .registryOrThrow(Registries.BIOME)
                .getHolderOrThrow(MOD_BIOME);
    }

    private static void paintBiome(GameTestHelper helper, BlockPos from, BlockPos to) {
        var result = FillBiomeCommand.fill(helper.getLevel(), from, to, modBiome(helper));
        require(helper, result.left().isPresent(), "fillbiome failed: " + result.right());
    }

    static <T> CompletableFuture<T> offThread(Supplier<T> task) {
        return CompletableFuture.supplyAsync(
                task, runnable -> new Thread(runnable, "eris-capture-test").start());
    }

    /** Waits briefly without ticking: only a call that needs no server thread can finish. */
    private static <T> T withoutTheServerThread(GameTestHelper helper, CompletableFuture<T> call) {
        try {
            return call.get(3, TimeUnit.SECONDS);
        } catch (Exception e) {
            helper.fail("The call waited for the server thread or failed: " + e);
            return null;
        }
    }

    /**
     * {@code succeedWhen} for a check that may throw. Inside a sequence the game only catches its
     * own assertion, so anything else, such as the {@code CompletionException} of a call that
     * failed on another thread, takes the whole server down. Such a failure is kept and fails every
     * later tick, so that a retry cannot pass over it.
     */
    static void eventually(GameTestHelper helper, Runnable check) {
        AtomicReference<String> broken = new AtomicReference<>();
        helper.succeedWhen(() -> {
            if (broken.get() == null) {
                try {
                    check.run();
                    return;
                } catch (GameTestAssertException e) {
                    throw e;
                } catch (RuntimeException e) {
                    System.getLogger("eris-test")
                            .log(System.Logger.Level.ERROR, "A GameTest check threw", e);
                    broken.set("The check threw " + e);
                }
            }
            helper.fail(broken.get());
        });
    }

    /**
     * Forgets a call that a stalled server thread could not answer in time, so that a later tick
     * makes it again. Any other failure stays, for the check to throw.
     */
    private static <T> void askAgainAfterAStall(
            GameTestHelper helper,
            AtomicReference<CompletableFuture<T>> call,
            int askedAtTick,
            int maxTicks,
            AtomicInteger retries) {
        CompletableFuture<T> answered = call.get();
        if (answered.isCompletedExceptionally()
                && ServerStalls.excuse(
                        answered.handle((value, failure) -> failure).join(),
                        helper.getLevel().getServer(),
                        askedAtTick,
                        maxTicks,
                        retries)) {
            call.set(null);
            helper.fail("asking again after a stall");
        }
    }

    private static int tick(GameTestHelper helper) {
        return helper.getLevel().getServer().getTickCount();
    }

    private static void awaitWallClock(CompletableFuture<?> future) {
        if (!future.isDone()) {
            java.util.concurrent.locks.LockSupport.parkNanos(1_000_000L);
        }
    }

    /** Whether other threads can see the chunk: its full-chunk future is done. */
    private static boolean published(GameTestHelper helper, ChunkPos pos) {
        var holder =
                helper.getLevel().getChunkSource().chunkMap.getVisibleChunkIfPresent(pos.toLong());
        return holder != null
                && holder.getFullChunkFuture().getNow(ChunkHolder.UNLOADED_LEVEL_CHUNK).isSuccess();
    }

    private static boolean savedAsFull(ServerLevel level, ChunkPos pos) {
        CollectFields fields = new CollectFields(new FieldSelector(StringTag.TYPE, "Status"));
        level.getChunkSource().chunkMap.chunkScanner().scanChunk(pos, fields).join();
        return ChunkLoads.isFull(fields.getResult());
    }

    private static boolean throwsA(Class<? extends RuntimeException> type, Runnable call) {
        try {
            call.run();
            return false;
        } catch (RuntimeException e) {
            return type.isInstance(e);
        }
    }

    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_capture")
    public static void aCaptureReadsTheChunkAndLaterWritesDoNotChangeIt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        McWorld world = overworld(helper);
        ChunkPos pos = forcedChunk(helper);
        try {
            BlockPos stone = at(pos, 3, 100, 5);
            BlockPos grass = at(pos, 7, 90, 9);
            set(helper, stone, Blocks.STONE.defaultBlockState());
            set(helper, grass, Blocks.STONE.defaultBlockState());
            set(helper, grass.above(), Blocks.SHORT_GRASS.defaultBlockState());
            // Cave air in a section that otherwise holds nothing: the game reads such a section as
            // air.
            // The game refuses to write air into an empty section, so a block goes in first.
            set(helper, at(pos, 0, 40, 0), Blocks.STONE.defaultBlockState());
            set(helper, at(pos, 1, 40, 1), Blocks.CAVE_AIR.defaultBlockState());
            set(helper, at(pos, 0, 40, 0), Blocks.AIR.defaultBlockState());
            world.dayTimeTotal(48_000L + 6_000L);
            ChunkCapture capture = view(helper, pos).capture(true, true, false).orElseThrow();

            require(helper, capture.minHeight() == level.getMinBuildHeight(), "min height");
            require(helper, capture.maxHeight() == level.getMaxBuildHeight(), "max height");
            require(helper, capture.dayTimeTotal() == 54_000L, "day time, not world age");
            for (int y = capture.minHeight(); y < capture.maxHeight(); y++) {
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        BlockPos cell = at(pos, x, y, z);
                        String live = world.blockState(cell.getX(), cell.getY(), cell.getZ());
                        require(
                                helper,
                                capture.blockState(x, y, z) == live,
                                "cell " + cell + " " + capture.blockState(x, y, z) + " " + live);
                    }
                }
            }
            int columns = 0;
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    BlockPos cell = at(pos, x, 0, z);
                    int live = world.highestBlockY(cell.getX(), cell.getZ(), "MOTION_BLOCKING");
                    require(helper, capture.highestBlockY(x, z) == live, "height " + x + " " + z);
                    columns += live == 100 || live == 90 ? 1 : 0;
                }
            }
            require(helper, columns == 2, "the two raised columns, short grass not counted");
            var sections = level.getChunk(pos.x, pos.z).getSections();
            for (int i = 0; i < sections.length; i++) {
                require(
                        helper,
                        capture.sectionEmpty(i) == sections[i].hasOnlyAir(),
                        "section " + i);
            }
            String stoneState = capture.blockState(3, 100, 5);
            require(helper, stoneState.equals("minecraft:stone"), stoneState);
            require(helper, stoneState == capture.blockState(7, 90, 9), "one instance per state");
            require(helper, capture.containsState("minecraft:stone"), "has stone");
            require(helper, capture.containsState("minecraft:air"), "has air");
            require(helper, capture.blockState(1, 40, 1).equals("minecraft:air"), "as the world");
            require(helper, !capture.containsState("stone"), "only the canonical form");
            require(helper, !capture.containsState("minecraft:diamond_block"), "no diamond");
            require(helper, !capture.containsState("minecraft:nothing"), "unknown state");
            require(helper, capture.containsBiome("minecraft:plains"), "has plains");
            require(helper, !capture.containsBiome("erismod:glow"), "no mod biome yet");

            // Later writes: more states than the palette held, a new height, another biome.
            set(helper, stone, Blocks.DIAMOND_BLOCK.defaultBlockState());
            set(helper, stone.above(20), Blocks.GOLD_BLOCK.defaultBlockState());
            int n = 0;
            for (var block :
                    List.of(
                            Blocks.DIRT,
                            Blocks.SAND,
                            Blocks.GRAVEL,
                            Blocks.CLAY,
                            Blocks.OBSIDIAN,
                            Blocks.GLASS,
                            Blocks.BRICKS,
                            Blocks.TNT,
                            Blocks.SPONGE,
                            Blocks.ICE,
                            Blocks.MELON,
                            Blocks.PUMPKIN,
                            Blocks.BOOKSHELF,
                            Blocks.BEDROCK,
                            Blocks.COBBLESTONE,
                            Blocks.GLOWSTONE,
                            Blocks.NETHERRACK)) {
                set(helper, at(pos, n++ % 16, 101, 2), block.defaultBlockState());
            }
            paintBiome(helper, at(pos, 0, 96, 0), at(pos, 15, 111, 15));
            world.dayTimeTotal(60_000L);

            require(helper, capture.blockState(3, 100, 5) == stoneState, "block unchanged");
            require(helper, capture.blockState(3, 120, 5).equals("minecraft:air"), "still air");
            require(helper, capture.blockState(0, 101, 2).equals("minecraft:air"), "still air");
            require(helper, capture.highestBlockY(3, 5) == 100, "height unchanged");
            require(helper, !capture.containsState("minecraft:diamond_block"), "palette copy");
            require(helper, capture.biome(3, 100, 5).equals("minecraft:plains"), "biome kept");
            require(helper, !capture.containsBiome("erismod:glow"), "biomes are a copy");
            require(helper, capture.dayTimeTotal() == 54_000L, "time kept");
        } finally {
            release(helper, pos);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_capture")
    public static void moddedStatesAndBiomesKeepTheirKeys(GameTestHelper helper) {
        McWorld world = overworld(helper);
        ChunkPos pos = forcedChunk(helper);
        try {
            BlockPos crate = at(pos, 2, 150, 3);
            set(
                    helper,
                    crate,
                    TestModBlocks.CRATE
                            .defaultBlockState()
                            .setValue(BlockStateProperties.POWERED, true));
            paintBiome(helper, at(pos, 0, 144, 0), at(pos, 15, 159, 15));
            ChunkCapture capture = view(helper, pos).capture(false, true, false).orElseThrow();

            String state = capture.blockState(2, 150, 3);
            require(helper, state.equals("erismod:crate[powered=true]"), state);
            require(helper, capture.containsState(state), "contains the modded state");
            require(helper, !capture.containsState("erismod:crate[powered=false]"), "not the off");
            String biome = capture.biome(2, 150, 3);
            require(helper, biome.equals("erismod:glow"), biome);
            require(helper, biome == capture.biome(14, 156, 14), "one instance per biome");
            require(helper, capture.containsBiome("erismod:glow"), "contains the mod biome");
            require(helper, capture.biome(2, 60, 3).equals("minecraft:plains"), "below: plains");
            require(
                    helper,
                    world.biome(crate.getX(), crate.getY(), crate.getZ()) == biome,
                    "the world answers the same instance");

            // The game's own value at the world position; above y 80 the noise makes it matter.
            float expected =
                    ((BiomeAccess) (Object) modBiome(helper).value()).eris$getTemperature(crate);
            require(
                    helper,
                    dev.brms.eris.mc1211.platform.MixinAudit.isApplied("BiomeAccess"),
                    "BiomeAccess applied");
            require(
                    helper,
                    capture.biomeTemperature(2, 150, 3) == expected,
                    "temperature " + capture.biomeTemperature(2, 150, 3) + " " + expected);

            require(
                    helper,
                    throwsA(IllegalArgumentException.class, () -> capture.blockState(16, 0, 0)),
                    "x out of range");
            require(
                    helper,
                    throwsA(IllegalArgumentException.class, () -> capture.biome(0, 0, -1)),
                    "z out of range");
            require(
                    helper,
                    throwsA(
                            IllegalArgumentException.class,
                            () -> capture.blockState(0, capture.maxHeight(), 0)),
                    "y above");
            require(
                    helper,
                    throwsA(
                            IllegalArgumentException.class,
                            () -> capture.blockState(0, capture.minHeight() - 1, 0)),
                    "y below");
            require(
                    helper,
                    throwsA(IllegalArgumentException.class, () -> capture.sectionEmpty(24)),
                    "section out of range");
            require(
                    helper,
                    throwsA(IllegalStateException.class, () -> capture.highestBlockY(0, 0)),
                    "no height map");
            require(
                    helper,
                    throwsA(IllegalStateException.class, () -> capture.skyLight(0, 0, 0)),
                    "no sky light");
            require(
                    helper,
                    throwsA(IllegalStateException.class, () -> capture.blockLight(0, 0, 0)),
                    "no block light");
            ChunkCapture bare = view(helper, pos).capture(false, false, false).orElseThrow();
            require(
                    helper,
                    throwsA(IllegalStateException.class, () -> bare.biome(0, 0, 0))
                            && throwsA(
                                    IllegalStateException.class,
                                    () -> bare.containsBiome("minecraft:plains"))
                            && throwsA(
                                    IllegalStateException.class,
                                    () -> bare.biomeTemperature(0, 0, 0)),
                    "no biomes");
        } finally {
            release(helper, pos);
        }
        helper.succeed();
    }

    /**
     * Light is copied layer by layer. Far above the ground there are sections without a layer: the
     * capture answers as CraftChunk does on Paper, full sky and no block light.
     */
    @GameTest(template = "empty", timeoutTicks = 20000, batch = "eris_capture")
    public static void lightIsCopiedAndAMissingLayerIsFullSkyAndNoBlockLight(
            GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos pos = forcedChunk(helper);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                set(helper, at(pos, x, 200, z), Blocks.STONE.defaultBlockState());
            }
        }
        BlockPos lamp = at(pos, 8, 201, 8);
        set(helper, lamp, Blocks.GLOWSTONE.defaultBlockState());
        BlockPos shaded = at(pos, 8, 199, 8);
        AtomicInteger settled = new AtomicInteger();
        eventually(
                helper,
                () -> {
                    java.util.concurrent.locks.LockSupport.parkNanos(1_000_000L);
                    require(
                            helper,
                            level.getBrightness(LightLayer.SKY, shaded) < 15
                                    && level.getBrightness(LightLayer.BLOCK, lamp.above()) == 14,
                            "light pending");
                    require(helper, settled.incrementAndGet() > 40, "settling");
                    ChunkCapture capture =
                            view(helper, pos).capture(false, false, true).orElseThrow();
                    var listeners =
                            List.of(
                                    level.getLightEngine().getLayerListener(LightLayer.SKY),
                                    level.getLightEngine().getLayerListener(LightLayer.BLOCK));
                    int missing = 0;
                    var chunk = level.getChunk(pos.x, pos.z);
                    for (int i = 0; i < chunk.getSectionsCount(); i++) {
                        var section =
                                net.minecraft.core.SectionPos.of(
                                        pos, chunk.getSectionYFromSectionIndex(i));
                        for (int kind = 0; kind < 2; kind++) {
                            boolean sky = kind == 0;
                            boolean present = listeners.get(kind).getDataLayerData(section) != null;
                            missing += present ? 0 : 1;
                            for (int cell = 0; cell < 4096; cell++) {
                                int x = cell & 15;
                                int z = cell >> 4 & 15;
                                int y = section.minBlockY() + (cell >> 8);
                                int got =
                                        sky
                                                ? capture.skyLight(x, y, z)
                                                : capture.blockLight(x, y, z);
                                int expected =
                                        present
                                                ? level.getBrightness(
                                                        sky ? LightLayer.SKY : LightLayer.BLOCK,
                                                        at(pos, x, y, z))
                                                : sky ? 15 : 0;
                                require(
                                        helper,
                                        got == expected,
                                        (sky ? "sky " : "block ")
                                                + at(pos, x, y, z)
                                                + " "
                                                + got
                                                + " expected "
                                                + expected);
                            }
                        }
                    }
                    require(helper, missing > 0, "premise: some section has no light layer");
                    require(helper, capture.blockLight(8, 202, 8) == 14, "beside the lamp");
                    require(helper, capture.skyLight(8, 199, 8) < 15, "shaded by the platform");

                    // The copy does not follow the live layers.
                    int before = capture.blockLight(8, 202, 8);
                    set(helper, lamp, Blocks.AIR.defaultBlockState());
                    require(helper, capture.blockLight(8, 202, 8) == before, "light is a copy");
                    release(helper, pos);
                });
    }

    @GameTest(template = "empty", timeoutTicks = 20000, batch = "eris_capture")
    public static void anotherThreadGetsACopyMadeOnTheServerThread(GameTestHelper helper) {
        ChunkPos pos = forcedChunk(helper);
        set(helper, at(pos, 4, 70, 4), Blocks.STONE.defaultBlockState());
        ChunkBridge chunk = view(helper, pos);
        AtomicReference<CompletableFuture<Optional<ChunkCapture>>> call = new AtomicReference<>();
        AtomicBoolean doneWithoutTheServerThread = new AtomicBoolean();
        AtomicInteger asked = new AtomicInteger();
        AtomicInteger retries = new AtomicInteger();
        eventually(
                helper,
                () -> {
                    if (call.get() == null) {
                        // Once published, another thread could read the chunk by itself.
                        java.util.concurrent.locks.LockSupport.parkNanos(1_000_000L);
                        require(helper, published(helper, pos), "publishing");
                        set(helper, at(pos, 5, 70, 4), Blocks.AIR.defaultBlockState());
                        asked.set(tick(helper));
                        call.set(offThread(() -> chunk.capture(true, true, true)));
                        // The server thread is busy here, so it cannot have made a copy yet.
                        java.util.concurrent.locks.LockSupport.parkNanos(200_000_000L);
                        doneWithoutTheServerThread.set(call.get().isDone());
                        // Written before the server thread serves the request: it is in the copy.
                        set(helper, at(pos, 5, 70, 4), Blocks.DIRT.defaultBlockState());
                    }
                    awaitWallClock(call.get());
                    require(helper, call.get().isDone(), "pending");
                    askAgainAfterAStall(
                            helper, call, asked.get(), ServerStalls.STALLED_TICKS, retries);
                    require(
                            helper,
                            !doneWithoutTheServerThread.get(),
                            "the capture did not wait for the server thread");
                    ChunkCapture capture = call.get().join().orElseThrow();
                    require(
                            helper,
                            capture.blockState(4, 70, 4).equals("minecraft:stone"),
                            "stone");
                    require(helper, capture.blockState(5, 70, 4).equals("minecraft:dirt"), "dirt");
                    require(
                            helper,
                            offThread(() -> capture.blockState(4, 70, 4))
                                    .join()
                                    .equals("minecraft:stone"),
                            "readable from any thread");
                    release(helper, pos);
                });
    }

    /** A chunk saved as fully generated is loaded, from the server thread and from another. */
    @GameTest(template = "empty", timeoutTicks = 20000, batch = "eris_capture")
    public static void aSavedChunkIsLoadedForACapture(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos onServer = farChunk();
        ChunkPos off = farChunk();
        for (ChunkPos pos : List.of(onServer, off)) {
            level.getChunk(pos.x, pos.z);
            set(helper, at(pos, 1, 80, 1), Blocks.GOLD_BLOCK.defaultBlockState());
        }
        level.getChunkSource().save(true);
        require(helper, savedAsFull(level, onServer) && savedAsFull(level, off), "saved");
        AtomicReference<CompletableFuture<Optional<ChunkCapture>>> call = new AtomicReference<>();
        AtomicInteger asked = new AtomicInteger();
        AtomicInteger retries = new AtomicInteger();
        eventually(
                helper,
                () -> {
                    if (call.get() == null) {
                        // Out of memory, not only without a ticket: hasChunk says no while
                        // the chunk waits to unload, and a capture then copies it without
                        // loading anything.
                        McWorld world = overworld(helper);
                        require(
                                helper,
                                !world.isChunkLoaded(onServer.x, onServer.z)
                                        && !world.isChunkLoaded(off.x, off.z),
                                "waiting for unload");
                        ChunkCapture capture =
                                view(helper, onServer).capture(false, false, false).orElseThrow();
                        require(
                                helper,
                                capture.blockState(1, 80, 1).equals("minecraft:gold_block"),
                                "server thread load");
                        ChunkBridge chunk = view(helper, off);
                        asked.set(tick(helper));
                        call.set(offThread(() -> chunk.capture(false, false, false)));
                    }
                    awaitWallClock(call.get());
                    require(helper, call.get().isDone(), "off-thread load pending");
                    askAgainAfterAStall(
                            helper, call, asked.get(), ServerStalls.STALLED_LOAD_TICKS, retries);
                    require(
                            helper,
                            call.get()
                                    .join()
                                    .orElseThrow()
                                    .blockState(1, 80, 1)
                                    .equals("minecraft:gold_block"),
                            "off-thread load");
                });
    }

    @GameTest(template = "empty", timeoutTicks = 20000, batch = "eris_capture")
    public static void aChunkThatWasNeverGeneratedStaysThatWay(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos onServer = farChunk();
        ChunkPos off = farChunk();
        // A neighbour of a generated chunk is in memory, partly generated.
        ChunkPos full = farChunk();
        level.getChunk(full.x, full.z);
        ChunkPos partial = new ChunkPos(full.x + 2, full.z);
        require(
                helper,
                view(helper, onServer).capture(true, true, true).isEmpty(),
                "server thread: empty");
        require(
                helper,
                view(helper, partial).capture(true, true, true).isEmpty(),
                "partly generated: empty");
        ChunkBridge chunk = view(helper, off);
        AtomicReference<CompletableFuture<Optional<ChunkCapture>>> call = new AtomicReference<>();
        AtomicInteger asked = new AtomicInteger();
        AtomicInteger retries = new AtomicInteger();
        AtomicInteger ticks = new AtomicInteger();
        eventually(
                helper,
                () -> {
                    if (call.get() == null) {
                        asked.set(tick(helper));
                        call.set(offThread(() -> chunk.capture(true, true, true)));
                    }
                    awaitWallClock(call.get());
                    require(helper, call.get().isDone(), "pending");
                    askAgainAfterAStall(
                            helper, call, asked.get(), ServerStalls.STALLED_LOAD_TICKS, retries);
                    require(helper, call.get().join().isEmpty(), "off-thread: empty");
                    require(helper, ticks.incrementAndGet() > 40, "give a generation time to show");
                    level.getChunkSource().save(true);
                    for (ChunkPos pos : List.of(onServer, off, partial)) {
                        require(
                                helper,
                                !level.getChunkSource().hasChunk(pos.x, pos.z),
                                "loaded " + pos);
                        require(helper, !savedAsFull(level, pos), "generated " + pos);
                    }
                });
    }

    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_capture")
    public static void theBiomeOfAChunkThatIsNotLoadedComesFromTheGenerator(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        McWorld world = overworld(helper);
        ChunkPos pos = farChunk();
        BlockPos cell = at(pos, 5, 70, 5);
        String onServer = world.biome(cell.getX(), cell.getY(), cell.getZ());
        require(helper, onServer.equals("minecraft:plains"), "the flat world: " + onServer);
        String off =
                withoutTheServerThread(
                        helper,
                        offThread(() -> world.biome(cell.getX(), cell.getY(), cell.getZ())));
        require(helper, off == onServer, "off-thread, same instance, without a tick");
        require(helper, !level.getChunkSource().hasChunk(pos.x, pos.z), "nothing was loaded");
        level.getChunkSource().save(true);
        require(helper, !savedAsFull(level, pos), "nothing was generated");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 20000, batch = "eris_capture")
    public static void theStoredBiomeOfALoadedChunkIsReadWithoutAHop(GameTestHelper helper) {
        McWorld world = overworld(helper);
        ChunkPos pos = forcedChunk(helper);
        paintBiome(helper, at(pos, 0, 64, 0), at(pos, 15, 79, 15));
        BlockPos cell = at(pos, 5, 70, 5);
        require(
                helper,
                world.biome(cell.getX(), cell.getY(), cell.getZ()).equals("erismod:glow"),
                "server thread reads the stored cell");
        AtomicInteger ticks = new AtomicInteger();
        eventually(
                helper,
                () -> {
                    // A chunk is published to other threads at the next tick.
                    require(helper, ticks.incrementAndGet() > 5, "publishing");
                    String off =
                            withoutTheServerThread(
                                    helper,
                                    offThread(() ->
                                            world.biome(cell.getX(), cell.getY(), cell.getZ())));
                    require(helper, off.equals("erismod:glow"), "off-thread: " + off);
                    release(helper, pos);
                });
    }

    @GameTest(template = "empty", timeoutTicks = 20000, batch = "eris_capture")
    public static void pendingLootIsReadAndNeverRolled(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        McWorld world = overworld(helper);
        ChunkPos pos = forcedChunk(helper);
        BlockPos chest = at(pos, 1, 100, 1);
        BlockPos barrel = at(pos, 2, 100, 1);
        BlockPos furnace = at(pos, 3, 100, 1);
        BlockPos crate = at(pos, 4, 100, 1);
        BlockPos machine = at(pos, 5, 100, 1);
        set(helper, chest, Blocks.CHEST.defaultBlockState());
        set(helper, barrel, Blocks.BARREL.defaultBlockState());
        set(helper, furnace, Blocks.FURNACE.defaultBlockState());
        set(helper, crate, TestModBlocks.CRATE.defaultBlockState());
        set(helper, machine, TestModBlocks.MACHINE.defaultBlockState());
        var dungeon = (ChestBlockEntity) level.getBlockEntity(chest);
        dungeon.setLootTable(BuiltInLootTables.SIMPLE_DUNGEON, 42L);
        var modded = (TestModBlocks.CrateEntity) level.getBlockEntity(crate);
        modded.setLootTable(BuiltInLootTables.ABANDONED_MINESHAFT);

        Supplier<List<Optional<BlockLoot>>> read =
                () ->
                        List.of(chest, barrel, furnace, crate, machine, chest.above()).stream()
                                .map(p -> world.blockLoot(p.getX(), p.getY(), p.getZ()))
                                .toList();
        List<Optional<BlockLoot>> expected =
                List.of(
                        Optional.of(new BlockLoot("minecraft:chests/simple_dungeon", 42L)),
                        Optional.of(new BlockLoot(null, 0)),
                        Optional.empty(),
                        Optional.of(new BlockLoot("minecraft:chests/abandoned_mineshaft", 0)),
                        Optional.empty(),
                        Optional.empty());
        require(helper, read.get().equals(expected), "server thread: " + read.get());
        require(helper, read.get().equals(expected), "a second read: " + read.get());
        AtomicReference<CompletableFuture<List<Optional<BlockLoot>>>> call =
                new AtomicReference<>();
        AtomicInteger ticks = new AtomicInteger();
        eventually(
                helper,
                () -> {
                    require(helper, ticks.incrementAndGet() > 5, "publishing");
                    if (call.get() == null) {
                        call.set(offThread(read));
                    }
                    awaitWallClock(call.get());
                    require(helper, call.get().isDone(), "pending");
                    require(
                            helper,
                            call.get().join().equals(expected),
                            "other thread " + call.get().join());
                    // The fields themselves: any inventory method would roll the loot.
                    require(
                            helper,
                            dungeon.getLootTable() == BuiltInLootTables.SIMPLE_DUNGEON
                                    && dungeon.getLootTableSeed() == 42L,
                            "the chest loot is still pending");
                    require(
                            helper,
                            modded.getLootTable() == BuiltInLootTables.ABANDONED_MINESHAFT,
                            "the modded loot is still pending");
                    release(helper, pos);
                });
    }

    /**
     * A chunk with a ticket that is still being generated: every bridge read that may not wait
     * answers without finishing it.
     */
    // Alone: a listener of another test that loads a chunk would finish the generation.
    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_capture_generating")
    public static void aChunkThatIsStillGeneratingIsNotWaitedFor(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        McWorld world = overworld(helper);
        var cache = level.getChunkSource();
        // Every call is judged, so that one wrong answer does not hide the next.
        List<String> wrong = new java.util.ArrayList<>();
        for (String call : List.of("biome", "capture", "handle", "loaded", "generated")) {
            ChunkPos pos = farChunk();
            cache.addRegionTicket(HOLD, pos, 0, pos);
            try {
                cache.tick(() -> false, false);
                require(helper, cache.hasChunk(pos.x, pos.z), "premise: ticketed");
                require(helper, cache.getChunkNow(pos.x, pos.z) == null, "premise: generating");
                boolean right =
                        switch (call) {
                            case "biome" ->
                                    world.biome(pos.getMinBlockX(), 60, pos.getMinBlockZ())
                                            .equals("minecraft:plains");
                            case "capture" -> view(helper, pos).capture(true, true, true).isEmpty();
                            case "handle" -> view(helper, pos).nativeHandle() == null;
                            case "loaded" -> !view(helper, pos).isLoaded();
                            default -> !world.isChunkGenerated(pos.x, pos.z);
                        };
                if (!right) {
                    wrong.add(call + ": wrong answer");
                }
                // A look at the disk runs queued work, so only the others are exact.
                if (!call.equals("capture")
                        && !call.equals("generated")
                        && cache.getChunkNow(pos.x, pos.z) != null) {
                    wrong.add(call + ": waited for the generation");
                }
            } finally {
                cache.removeRegionTicket(HOLD, pos, 0, pos);
            }
        }
        require(helper, wrong.isEmpty(), wrong.toString());
        helper.succeed();
    }

    /**
     * {@code ChunkEvent.Unload} fires before the save: a load from inside it would read the old
     * file and make it the live chunk.
     */
    @GameTest(template = "empty", timeoutTicks = 20000, batch = "eris_capture")
    public static void aCaptureWhileTheChunkUnloadsKeepsTheLastChange(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        McWorld world = overworld(helper);
        ChunkPos captured = farChunk();
        ChunkPos loaded = farChunk();
        for (ChunkPos pos : List.of(captured, loaded)) {
            level.getChunk(pos.x, pos.z);
            set(helper, at(pos, 1, 80, 1), Blocks.GOLD_BLOCK.defaultBlockState());
        }
        level.getChunkSource().save(true);
        for (ChunkPos pos : List.of(captured, loaded)) {
            set(helper, at(pos, 1, 80, 1), Blocks.DIAMOND_BLOCK.defaultBlockState());
        }
        Map<ChunkPos, String> seen = new ConcurrentHashMap<>();
        Consumer<ChunkEvent.Unload> listener =
                event -> {
                    ChunkPos pos = event.getChunk().getPos();
                    if (event.getLevel() != level || seen.containsKey(pos)) {
                        return;
                    }
                    if (!pos.equals(captured) && !pos.equals(loaded)) {
                        return;
                    }
                    // Loading another chunk makes the game publish its chunk map, so that the
                    // unloading chunk is no longer found in it: the case that would read the file.
                    ChunkPos other = farChunk();
                    level.getChunk(other.x, other.z);
                    if (level.getChunkSource().getChunkNow(pos.x, pos.z) != null) {
                        // Recorded, not thrown: this runs inside the game's unload.
                        seen.put(pos, "premise: the game still finds the chunk");
                        return;
                    }
                    if (pos.equals(captured)) {
                        seen.put(
                                pos,
                                view(helper, pos)
                                        .capture(false, false, false)
                                        .map(c -> c.blockState(1, 80, 1))
                                        .orElse("empty"));
                    } else if (pos.equals(loaded)) {
                        seen.put(pos, world.chunk(pos.x, pos.z, false).isPresent() ? "yes" : "no");
                    }
                };
        NeoForge.EVENT_BUS.addListener(ChunkEvent.Unload.class, listener);
        AtomicInteger after = new AtomicInteger();
        eventually(
                helper,
                () -> {
                    java.util.concurrent.locks.LockSupport.parkNanos(500_000L);
                    require(helper, seen.size() == 2, "waiting for both unloads");
                    require(helper, after.incrementAndGet() > 40, "give a stale load time to show");
                    NeoForge.EVENT_BUS.unregister(listener);
                    require(
                            helper,
                            seen.get(captured).equals("minecraft:diamond_block"),
                            "the capture saw " + seen.get(captured));
                    require(helper, seen.get(loaded).equals("yes"), "the unloading chunk exists");
                    for (ChunkPos pos : List.of(captured, loaded)) {
                        require(
                                helper,
                                level.getBlockState(at(pos, 1, 80, 1)).is(Blocks.DIAMOND_BLOCK),
                                "the last change was lost at " + pos);
                    }
                });
    }

    /** Inside the event a chunk that was not changed is used as it is: nothing loads it again. */
    @GameTest(template = "empty", timeoutTicks = 20000, batch = "eris_capture")
    public static void anUnchangedChunkIsNotLoadedAgainInsideItsUnload(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        McWorld world = overworld(helper);
        ChunkPos pos = farChunk();
        level.getChunk(pos.x, pos.z);
        BlockPos cell = at(pos, 5, 70, 5);
        set(helper, at(pos, 1, 80, 1), Blocks.DIAMOND_BLOCK.defaultBlockState());
        paintBiome(helper, at(pos, 0, 64, 0), at(pos, 15, 79, 15));
        level.getChunkSource().save(true);
        AtomicBoolean inside = new AtomicBoolean();
        AtomicInteger loads = new AtomicInteger();
        AtomicReference<String> seen = new AtomicReference<>();
        Consumer<ChunkEvent.Load> load =
                event -> {
                    if (event.getLevel() == level
                            && inside.get()
                            && event.getChunk().getPos().equals(pos)) {
                        loads.incrementAndGet();
                    }
                };
        Consumer<ChunkEvent.Unload> unload =
                event -> {
                    if (event.getLevel() != level
                            || seen.get() != null
                            || !event.getChunk().getPos().equals(pos)) {
                        return;
                    }
                    ChunkPos other = farChunk();
                    level.getChunk(other.x, other.z);
                    if (level.getChunkSource().getChunkNow(pos.x, pos.z) != null) {
                        seen.set("premise: the game still finds the chunk");
                        return;
                    }
                    inside.set(true);
                    String block =
                            view(helper, pos)
                                    .capture(false, false, false)
                                    .map(c -> c.blockState(1, 80, 1))
                                    .orElse("empty");
                    boolean present = world.chunk(pos.x, pos.z, true).isPresent();
                    String biome = world.biome(cell.getX(), cell.getY(), cell.getZ());
                    inside.set(false);
                    seen.set(block + " " + present + " " + biome);
                };
        NeoForge.EVENT_BUS.addListener(ChunkEvent.Load.class, load);
        NeoForge.EVENT_BUS.addListener(ChunkEvent.Unload.class, unload);
        eventually(
                helper,
                () -> {
                    java.util.concurrent.locks.LockSupport.parkNanos(500_000L);
                    require(helper, seen.get() != null, "waiting for the unload");
                    NeoForge.EVENT_BUS.unregister(load);
                    NeoForge.EVENT_BUS.unregister(unload);
                    require(
                            helper,
                            seen.get().equals("minecraft:diamond_block true erismod:glow"),
                            seen.get());
                    require(
                            helper,
                            loads.get() == 0,
                            "the chunk was loaded again inside its unload");
                });
    }

    /**
     * After the event the game strips the unloading object, so a read later in the same tick must
     * load the chunk again.
     */
    @GameTest(template = "empty", timeoutTicks = 20000, batch = "eris_capture")
    public static void aChunkUnloadedEarlierInTheTickIsLoadedAgain(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        McWorld world = overworld(helper);
        ChunkPos pos = forcedChunk(helper);
        BlockPos lamp = at(pos, 1, 82, 1);
        set(helper, at(pos, 1, 80, 1), Blocks.DIAMOND_BLOCK.defaultBlockState());
        set(helper, lamp, Blocks.GLOWSTONE.defaultBlockState());
        AtomicBoolean released = new AtomicBoolean();
        AtomicBoolean unloaded = new AtomicBoolean();
        AtomicReference<String> seen = new AtomicReference<>();
        Consumer<ChunkEvent.Unload> unload =
                event -> {
                    if (event.getLevel() == level
                            && released.get()
                            && event.getChunk().getPos().equals(pos)) {
                        unloaded.set(true);
                    }
                };
        // The end of the level's tick: after the save, before the server tick ends.
        Consumer<LevelTickEvent.Post> afterwards =
                event -> {
                    if (event.getLevel() != level || !unloaded.get() || seen.get() != null) {
                        return;
                    }
                    ChunkPos other = farChunk();
                    level.getChunk(other.x, other.z);
                    ChunkCapture capture =
                            view(helper, pos).capture(false, false, true).orElseThrow();
                    var chunk = world.chunk(pos.x, pos.z, true).orElseThrow();
                    seen.set(
                            capture.blockState(1, 80, 1)
                                    + " light="
                                    + capture.blockLight(1, 82, 1)
                                    + " loaded="
                                    + chunk.isLoaded()
                                    + " handle="
                                    + (chunk.nativeHandle() != null));
                };
        NeoForge.EVENT_BUS.addListener(ChunkEvent.Unload.class, unload);
        NeoForge.EVENT_BUS.addListener(LevelTickEvent.Post.class, afterwards);
        eventually(
                helper,
                () -> {
                    java.util.concurrent.locks.LockSupport.parkNanos(500_000L);
                    if (!released.get()) {
                        require(helper, level.getBrightness(LightLayer.BLOCK, lamp) == 15, "light");
                        level.getChunkSource().save(true);
                        released.set(true);
                        release(helper, pos);
                    }
                    require(helper, seen.get() != null, "waiting for the unload");
                    NeoForge.EVENT_BUS.unregister(unload);
                    NeoForge.EVENT_BUS.unregister(afterwards);
                    require(
                            helper,
                            seen.get()
                                    .equals(
                                            "minecraft:diamond_block light=15 loaded=true handle=true"),
                            seen.get());
                });
    }

    /** A copy of a light layer does not follow writes to the live array. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_capture")
    public static void theLightOfACaptureDoesNotShareTheLiveArrays(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos pos = forcedChunk(helper);
        var chunk = level.getChunk(pos.x, pos.z);
        int checked = 0;
        for (LightLayer kind : LightLayer.values()) {
            for (int i = 0; i < chunk.getSectionsCount(); i++) {
                int sectionY = chunk.getSectionYFromSectionIndex(i);
                var live =
                        level.getLightEngine()
                                .getLayerListener(kind)
                                .getDataLayerData(net.minecraft.core.SectionPos.of(pos, sectionY));
                if (live == null) {
                    continue;
                }
                ChunkCapture capture = view(helper, pos).capture(false, false, true).orElseThrow();
                int y = (sectionY << 4) + 2;
                int was = live.get(3, 2, 5);
                live.set(3, 2, 5, was ^ 7);
                int got =
                        kind == LightLayer.SKY
                                ? capture.skyLight(3, y, 5)
                                : capture.blockLight(3, y, 5);
                live.set(3, 2, 5, was);
                require(helper, got == was, "the capture shares a live " + kind + " layer");
                checked++;
            }
        }
        require(helper, checked > 0, "premise: some layer exists");
        release(helper, pos);
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_capture")
    public static void closingAnswersTheWaitingCallersAtOnce(GameTestHelper helper) {
        AsyncReads reads = reads(helper);
        // One waits in the queue, one for a load that never ends; then one comes too late.
        CompletableFuture<String> queued =
                offThread(() -> reads.hopAsync(CompletableFuture::new, () -> "closed"));
        java.util.concurrent.locks.LockSupport.parkNanos(200_000_000L);
        reads.close();
        require(
                helper,
                withoutTheServerThread(helper, queued).equals("closed"),
                "the waiting caller");
        require(
                helper,
                withoutTheServerThread(
                                helper,
                                offThread(() ->
                                        reads.hopAsync(
                                                () -> CompletableFuture.completedFuture("served"),
                                                () -> "closed")))
                        .equals("closed"),
                "a later caller");
        require(
                helper,
                withoutTheServerThread(
                        helper,
                        offThread(() ->
                                throwsA(
                                        IllegalStateException.class,
                                        () -> reads.hop(() -> "served")))),
                "a plain read fails at once");
        // Close comes before the stall: a stopping server still answers onClose.
        AsyncReads stalled = AsyncReadsGameTests.stalledReads(helper);
        stalled.close();
        require(
                helper,
                withoutTheServerThread(
                                helper,
                                offThread(() ->
                                        stalled.hopAsync(
                                                () -> CompletableFuture.completedFuture("served"),
                                                () -> "closed")))
                        .equals("closed"),
                "a caller after a stall and a close");
        helper.succeed();
    }

    /** A request that waits for a load leaves its place in the queue's limit once served. */
    // Alone: it needs ticks that no other test slows down.
    @GameTest(template = "empty", timeoutTicks = 20000, batch = "eris_capture_slow")
    public static void slowLoadsDoNotKeepOtherReadsOut(GameTestHelper helper) {
        AsyncReads reads = reads(helper);
        AtomicInteger served = new AtomicInteger();
        List<CompletableFuture<String>> slow = new java.util.ArrayList<>();
        for (int i = 0; i < 64; i++) {
            slow.add(
                    offThread(() ->
                            reads.hopAsync(
                                    () -> {
                                        served.incrementAndGet();
                                        return new CompletableFuture<>();
                                    },
                                    () -> "closed")));
        }
        AtomicReference<CompletableFuture<String>> next = new AtomicReference<>();
        eventually(
                helper,
                () -> {
                    java.util.concurrent.locks.LockSupport.parkNanos(1_000_000L);
                    require(helper, served.get() == 64, "serving: " + served.get());
                    if (next.get() == null) {
                        next.set(offThread(() -> reads.hop(() -> "read")));
                    }
                    require(helper, next.get().isDone(), "pending");
                    require(helper, next.get().join().equals("read"), "served");
                    require(
                            helper,
                            slow.stream().noneMatch(CompletableFuture::isDone),
                            "still loading");
                    reads.close();
                });
    }

    private static AsyncReads reads(GameTestHelper helper) {
        return new AsyncReads(helper.getLevel().getServer(), System.getLogger("eris-test"));
    }
}
