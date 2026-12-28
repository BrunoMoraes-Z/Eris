// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.bridge.WorldCreation;
import dev.brms.eris.bridge.WorldEnvironment;
import dev.brms.eris.bridge.WorldRequest;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.world.RuntimeLevel;
import dev.brms.eris.mc1211.platform.world.RuntimeLevels;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-068, track T2: a world a plugin creates, on the running server. Every test discards the
 * levels it made before it ends. The GameTest server's own terrain is flat and it has structures
 * switched off, so what differs in a created world is its own.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WorldCreateGameTests {

    private static final long SEED = 90_210_777L;

    private WorldCreateGameTests() {}

    @GameTest(template = "empty", batch = "world_create")
    public static void creatingWorldsIsOffUnlessSwitchedOn(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ErisGameBridge bridge = new ErisGameBridge(server, System.getLogger("eris-test"));
        try {
            WorldCreation answer = bridge.worldLifecycle().create(flat("t2_off"));
            check(reason(answer) == WorldCreation.Reason.SWITCHED_OFF, "off: " + answer);
            check(answer.toString().contains("create-worlds"), "names the key: " + answer);
            check(!Files.exists(server.getServerDirectory().resolve("t2_off")), "nothing written");
        } finally {
            bridge.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "world_create", timeoutTicks = 600)
    public static void aWorldIsCreatedWithItsEventsInOrder(GameTestHelper helper) {
        for (String mixin :
                List.of("RuntimeLevelWorldOptionsMixin", "RuntimeLevelStructureStartsMixin")) {
            check(MixinAudit.isApplied(mixin), mixin + " was not applied");
        }
        withWorlds(
                helper,
                worlds -> {
                    List<String> seen = new ArrayList<>();
                    worlds.listen(
                            LevelEvent.Load.class,
                            event -> {
                                if (isRuntime(event.getLevel(), "t2_events")) {
                                    seen.add("Load");
                                }
                            });
                    worlds.listen(
                            LevelEvent.CreateSpawnPosition.class,
                            event -> {
                                if (isRuntime(event.getLevel(), "t2_events")) {
                                    seen.add("spawn");
                                }
                            });
                    worlds.listen(
                            ChunkEvent.Load.class,
                            event -> {
                                if (isRuntime(event.getLevel(), "t2_events")
                                        && !seen.contains("chunk")) {
                                    seen.add("chunk");
                                }
                            });
                    worlds.bridge.worldHooks().init().subscribe(init -> seen.add("init"));
                    worlds.bridge.worldHooks().load().subscribe(load -> seen.add("loaded"));
                    WorldRequest request =
                            request("t2_events", WorldEnvironment.NORMAL, SEED, true);

                    WorldBridge world = worlds.ready(request);

                    check(
                            seen.equals(List.of("init", "Load", "spawn", "chunk", "loaded")),
                            "order: " + seen);
                    RuntimeLevel level = worlds.level("t2_events");
                    check(world.name().equals("t2_events"), world.name());
                    check(world.key().equals("minecraft:t2_events"), world.key());
                    check(world.nativeHandle() == level, "the bridge object's level");
                    check(world.seed() == SEED && level.getSeed() == SEED, "its own seed");
                    check(world.generatesStructures(), "its own structures flag");
                    check(!level.isFlat() && worlds.server.overworld().isFlat(), "not flat");
                    check(
                            level.getGameTime() == worlds.server.overworld().getGameTime(),
                            "game time");
                    check(
                            !worlds.server
                                    .registryAccess()
                                    .registryOrThrow(Registries.LEVEL_STEM)
                                    .containsKey(level.dimension().location()),
                            "not registered as a dimension");
                    Path folder = worlds.container.resolve("t2_events");
                    check(level.folder().equals(folder.toAbsolutePath().normalize()), "folder");
                    CompoundTag data = data(folder);
                    check(data.getBoolean("initialized"), "initialized");
                    check(
                            data.getInt("SpawnY") == level.getSharedSpawnPos().getY(),
                            "spawn stored");
                    check(Files.exists(folder.resolve("uid.dat")), "uid.dat in the folder");

                    WorldCreation again = worlds.create(request);
                    check(
                            again instanceof WorldCreation.Ready ready && ready.world() == world,
                            "the loaded world is returned: " + again);
                    check(seen.size() == 5, "no second event: " + seen);
                    check(
                            reason(worlds.create(keyed("t2_events", "minecraft:t2_other")))
                                    == WorldCreation.Reason.NAME_OR_KEY_TAKEN,
                            "the name is taken");
                    check(
                            reason(worlds.create(keyed("t2_other", "minecraft:t2_events")))
                                    == WorldCreation.Reason.NAME_OR_KEY_TAKEN,
                            "the key is taken");
                    check(
                            reason(worlds.create(keyed("t2_other", "minecraft:the_nether")))
                                    == WorldCreation.Reason.NAME_OR_KEY_TAKEN,
                            "a vanilla key is taken");
                    copy(folder, worlds.container.resolve("t2_copy"), "level.dat", "uid.dat");
                    check(
                            reason(worlds.create(flat("t2_copy")))
                                    == WorldCreation.Reason.DUPLICATE_UID,
                            "the same uid.dat");

                    worlds.discard("t2_events");
                    check(worlds.bridge.worlds().byName("t2_events").isEmpty(), "forgotten");
                    WorldBridge second = worlds.ready(request);
                    check(
                            second != world && second.uuid().equals(world.uuid()),
                            "the folder's UUID");
                    check(
                            !seen.subList(5, seen.size()).contains("spawn"),
                            "no second spawn search");
                });
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "world_create", timeoutTicks = 600)
    public static void savingWritesTheWorldAndNotTheMainLevelDat(GameTestHelper helper) {
        withWorlds(
                helper,
                worlds -> {
                    worlds.ready(flat("t2_save"));
                    RuntimeLevel level = worlds.level("t2_save");
                    Path folder = worlds.container.resolve("t2_save");
                    level.setDayTime(13_377);
                    level.setBlock(
                            new BlockPos(3, 100, 3), Blocks.GOLD_BLOCK.defaultBlockState(), 2);
                    List<WorldCreation> during = new ArrayList<>();
                    worlds.listen(
                            LevelEvent.Save.class,
                            event -> {
                                if (event.getLevel() == level) {
                                    during.add(worlds.create(flat("t2_saving")));
                                }
                            });

                    check(worlds.server.saveEverything(true, true, false), "saved");

                    check(data(folder).getLong("DayTime") == 13_377, "its level.dat was written");
                    check(Files.exists(folder.resolve("region/r.0.0.mca")), "its chunks");
                    check(
                            during.size() == 1
                                    && reason(during.get(0)) == WorldCreation.Reason.SAVING,
                            "refused while saving: " + during);
                    check(!Files.exists(worlds.container.resolve("t2_saving")), "nothing written");
                    Path main = worlds.server.getWorldPath(LevelResource.ROOT).resolve("level.dat");
                    check(Files.exists(main), "the main level.dat");
                    CompoundTag dimensions =
                            read(main)
                                    .getCompound("Data")
                                    .getCompound("WorldGenSettings")
                                    .getCompound("dimensions");
                    check(
                            !dimensions.isEmpty() && !dimensions.contains("minecraft:t2_save"),
                            "the main level.dat names it: " + dimensions.getAllKeys());
                });
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "world_create", timeoutTicks = 600)
    public static void twoWorldsOfOneGeneratorDifferBySeed(GameTestHelper helper) {
        withWorlds(
                helper,
                worlds -> {
                    ServerLevel nether = worlds.server.getLevel(ServerLevel.NETHER);
                    String before = column(nether);
                    long seed = nether.getSeed();
                    worlds.ready(request("t2_nether_a", WorldEnvironment.NETHER, 1, false));
                    worlds.ready(request("t2_nether_b", WorldEnvironment.NETHER, 2, false));
                    RuntimeLevel a = worlds.level("t2_nether_a");
                    RuntimeLevel b = worlds.level("t2_nether_b");
                    check(
                            a.getChunkSource().getGenerator()
                                            == nether.getChunkSource().getGenerator()
                                    && b.getChunkSource().getGenerator()
                                            == nether.getChunkSource().getGenerator(),
                            "one generator");
                    check(!blocks(a).equals(blocks(b)), "two terrains");
                    // With the server's seed a third world makes what the server's own dimension
                    // makes,
                    // so the worlds before it did not disturb the generator they share.
                    worlds.ready(request("t2_nether_same", WorldEnvironment.NETHER, seed, false));
                    check(
                            blocks(worlds.level("t2_nether_same")).equals(blocks(nether)),
                            "the server's nether is as without them");
                    check(
                            column(nether).equals(before) && nether.getSeed() == seed,
                            "nether as before");
                    check(
                            Files.isDirectory(worlds.container.resolve("t2_nether_a/DIM-1")),
                            "a nether lies in DIM-1");
                });
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "world_create", timeoutTicks = 1200)
    public static void structuresFollowTheWorldsOwnFlag(GameTestHelper helper) {
        withWorlds(
                helper,
                worlds -> {
                    check(
                            !worlds.server.getWorldData().worldGenOptions().generateStructures(),
                            "the test server has no structures");
                    worlds.ready(request("t2_ruins", WorldEnvironment.NETHER, SEED, true));
                    worlds.ready(request("t2_bare", WorldEnvironment.NETHER, SEED, false));
                    RuntimeLevel with = worlds.level("t2_ruins");
                    BlockPos found =
                            with.findNearestMapStructure(
                                    StructureTags.RUINED_PORTAL, BlockPos.ZERO, 100, false);
                    check(found != null, "a ruined portal is located");
                    ChunkPos at = new ChunkPos(found);
                    ChunkAccess chunk = with.getChunk(at.x, at.z, ChunkStatus.STRUCTURE_STARTS);
                    check(
                            chunk.getAllStarts().values().stream()
                                    .anyMatch(start -> start.isValid()),
                            "and is there: " + chunk.getAllStarts().keySet());
                    RuntimeLevel without = worlds.level("t2_bare");
                    check(
                            without.findNearestMapStructure(
                                            StructureTags.RUINED_PORTAL, BlockPos.ZERO, 100, false)
                                    == null,
                            "nothing is located without structures");
                    ChunkAccess bare = without.getChunk(at.x, at.z, ChunkStatus.STRUCTURE_STARTS);
                    check(
                            bare.getAllStarts().values().stream()
                                    .noneMatch(start -> start.isValid()),
                            "nor placed");
                });
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "world_create", timeoutTicks = 1200)
    public static void aListenerThatThrowsLeavesNoLevelAndNoLock(GameTestHelper helper) {
        withWorlds(
                helper,
                worlds -> {
                    for (String stage : List.of("load", "spawn", "error", "forced")) {
                        String name = "t2_fail_" + stage;
                        List<String> seen = new ArrayList<>();
                        Consumer<ServerLevel> fail =
                                level -> {
                                    // Chunks exist and are held when the listener gives up.
                                    level.getChunk(5, 5);
                                    if (stage.equals("forced")) {
                                        level.setChunkForced(8, 8, true);
                                    }
                                    if (stage.equals("error")) {
                                        throw new NoClassDefFoundError("gone_mod/Listener");
                                    }
                                    throw new IllegalStateException("broken mod");
                                };
                        Consumer<LevelEvent.Load> load =
                                event -> {
                                    if (isRuntime(event.getLevel(), name)) {
                                        seen.add("Load");
                                        if (!stage.equals("spawn")) {
                                            fail.accept((ServerLevel) event.getLevel());
                                        }
                                    }
                                };
                        Consumer<LevelEvent.CreateSpawnPosition> spawn =
                                event -> {
                                    if (isRuntime(event.getLevel(), name)) {
                                        fail.accept((ServerLevel) event.getLevel());
                                    }
                                };
                        Consumer<LevelEvent.Unload> unload =
                                event -> {
                                    if (isRuntime(event.getLevel(), name)) {
                                        seen.add("Unload");
                                    }
                                };
                        NeoForge.EVENT_BUS.addListener(
                                EventPriority.LOW, false, LevelEvent.Load.class, load);
                        NeoForge.EVENT_BUS.addListener(LevelEvent.CreateSpawnPosition.class, spawn);
                        NeoForge.EVENT_BUS.addListener(LevelEvent.Unload.class, unload);
                        WorldCreation answer;
                        long start = System.nanoTime();
                        try {
                            answer = worlds.create(flat(name));
                        } finally {
                            NeoForge.EVENT_BUS.unregister(load);
                            NeoForge.EVENT_BUS.unregister(spawn);
                            NeoForge.EVENT_BUS.unregister(unload);
                        }

                        check(reason(answer) == WorldCreation.Reason.FAILED, stage + ": " + answer);
                        check(
                                System.nanoTime() - start < 8_000_000_000L,
                                stage + ": the chunks drained in time");
                        check(seen.equals(List.of("Load", "Unload")), stage + ": " + seen);
                        check(worlds.find(name) == null, stage + ": no level");
                        check(worlds.bridge.worlds().byName(name).isEmpty(), stage + ": no world");
                        Path folder = worlds.container.resolve(name);
                        check(!data(folder).getBoolean("initialized"), stage + ": unfinished");
                        // The lock is free: the same folder opens again in this process.
                        worlds.ready(flat(name));
                        worlds.discard(name);
                        // And no file handle is left: on Windows this fails otherwise.
                        delete(folder);
                        check(!Files.exists(folder), stage + ": the folder can be deleted");
                    }
                });
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "world_create", timeoutTicks = 600)
    public static void forcedChunksAndTheSpawnAreItsOwn(GameTestHelper helper) {
        withWorlds(
                helper,
                worlds -> {
                    ServerLevel overworld = worlds.server.overworld();
                    BlockPos spawn = overworld.getSharedSpawnPos();
                    worlds.ready(flat("t2_forced"));
                    RuntimeLevel level = worlds.level("t2_forced");
                    level.setChunkForced(20, 20, true);
                    level.setDefaultSpawnPos(new BlockPos(100, 80, -100), 45);
                    check(
                            overworld.getSharedSpawnPos().equals(spawn),
                            "the overworld's spawn stays");
                    // As the server's saves do: a discard does not store the level's saved data.
                    level.save(null, true, false);
                    worlds.discard("t2_forced");
                    worlds.ready(flat("t2_forced"));
                    level = worlds.level("t2_forced");
                    check(
                            level.getForcedChunks().contains(ChunkPos.asLong(20, 20)),
                            "still forced");
                    check(
                            level.getSharedSpawnPos().equals(new BlockPos(100, 80, -100)),
                            "its spawn");
                    check(level.getSharedSpawnAngle() == 45, "its angle");
                    worlds.ready(
                            new WorldRequest(
                                    "t2_unkept",
                                    "minecraft:t2_unkept",
                                    WorldEnvironment.NORMAL,
                                    SEED,
                                    WorldRequest.Terrain.FLAT,
                                    "",
                                    false,
                                    false,
                                    false));
                    check(
                            worlds.level("t2_unkept")
                                            .getGameRules()
                                            .getInt(GameRules.RULE_SPAWN_CHUNK_RADIUS)
                                    == 0,
                            "spawn chunks not kept");
                    check(
                            overworld.getGameRules().getInt(GameRules.RULE_SPAWN_CHUNK_RADIUS) != 0,
                            "the server's rule stays");
                });
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "world_create", timeoutTicks = 600)
    public static void theSpawnSearchFeedsTheWatchdog(GameTestHelper helper) {
        withWorlds(
                helper,
                worlds -> {
                    List<Long> late = new ArrayList<>();
                    worlds.listen(
                            LevelEvent.CreateSpawnPosition.class,
                            event -> {
                                if (isRuntime(event.getLevel(), "t2_watchdog")) {
                                    // As after half a minute of searching.
                                    worlds.server.nextTickTimeNanos =
                                            Util.getNanos() - 30_000_000_000L;
                                }
                            });
                    // LOWEST: after the listener that feeds.
                    Consumer<ChunkEvent.Load> watch =
                            event -> {
                                if (isRuntime(event.getLevel(), "t2_watchdog")) {
                                    late.add(Util.getNanos() - worlds.server.nextTickTimeNanos);
                                }
                            };
                    NeoForge.EVENT_BUS.addListener(
                            EventPriority.LOWEST, false, ChunkEvent.Load.class, watch);
                    try {
                        worlds.ready(flat("t2_watchdog"));
                    } finally {
                        NeoForge.EVENT_BUS.unregister(watch);
                    }
                    check(!late.isEmpty(), "the search completed a chunk");
                    check(late.get(0) < 5_000_000_000L, "fed at the first chunk: " + late.get(0));
                });
        helper.succeed();
    }

    /** As while the server is still making its levels: the key is registered, no level is. */
    @GameTest(template = "empty", batch = "world_create")
    public static void aDimensionOfTheServerThatIsNotLoadedKeepsItsKey(GameTestHelper helper) {
        withWorlds(
                helper,
                worlds -> {
                    ServerLevel end = worlds.server.getLevel(ServerLevel.END);
                    remove(worlds.server, ServerLevel.END);
                    try {
                        check(
                                reason(worlds.create(keyed("t2_end", "minecraft:the_end")))
                                        == WorldCreation.Reason.NAME_OR_KEY_TAKEN,
                                "the key of a dimension that is not loaded");
                        check(!Files.exists(worlds.container.resolve("t2_end")), "nothing written");
                    } finally {
                        put(worlds.server, end);
                    }
                });
        helper.succeed();
    }

    @SuppressWarnings("deprecation")
    private static void remove(MinecraftServer server, ResourceKey<Level> key) {
        server.forgeGetWorldMap().remove(key);
    }

    @SuppressWarnings("deprecation")
    private static void put(MinecraftServer server, ServerLevel level) {
        server.forgeGetWorldMap().put(level.dimension(), level);
        server.markWorldsDirty();
    }

    /** A level discarded while its spawn chunks are still being made lets go of them. */
    @GameTest(template = "empty", batch = "world_create", timeoutTicks = 600)
    public static void discardingDuringGenerationDoesNotRunIntoTheDrainLimit(
            GameTestHelper helper) {
        withWorlds(
                helper,
                worlds -> {
                    worlds.ready(request("t2_busy", WorldEnvironment.NORMAL, SEED, true));
                    long start = System.nanoTime();
                    worlds.discard("t2_busy");
                    long taken = System.nanoTime() - start;
                    check(taken < 8_000_000_000L, "drained in " + taken / 1_000_000 + " ms");
                });
        helper.succeed();
    }

    /** Ticks as any level does, and survives a block changed off the server thread. */
    @GameTest(template = "empty", batch = "world_create_ticking", timeoutTicks = 400)
    public static void theLevelTicksUntilItIsDiscarded(GameTestHelper helper) {
        Path container = temporary();
        MinecraftServer server = helper.getLevel().getServer();
        ErisGameBridge bridge = new ErisGameBridge(server, System.getLogger("eris-test"));
        try {
            WorldCreation answer = lifecycle(bridge, container).create(flat("t2_ticking"));
            check(answer instanceof WorldCreation.Ready, answer.toString());
        } finally {
            bridge.close();
        }
        RuntimeLevel level = (RuntimeLevel) find(server, "t2_ticking");
        long dayTime = level.getDayTime();
        level.getChunk(0, 0);
        helper.runAfterDelay(
                20,
                () -> {
                    check(level.getDayTime() >= dayTime + 19, "it ticked: " + level.getDayTime());
                    Thread worker =
                            new Thread(() ->
                                    level.onBlockStateChange(
                                            new BlockPos(1, 70, 1),
                                            Blocks.AIR.defaultBlockState(),
                                            Blocks.COMPOSTER.defaultBlockState()));
                    worker.start();
                    try {
                        worker.join(5_000);
                    } catch (InterruptedException e) {
                        throw new GameTestAssertException(e.toString());
                    }
                    check(!worker.isAlive(), "the change did not block");
                    RuntimeLevels.discard(server, level, true);
                    helper.runAfterDelay(
                            5,
                            () -> {
                                check(find(server, "t2_ticking") == null, "gone");
                                delete(container);
                                helper.succeed();
                            });
                });
    }

    // --- helpers -----------------------------------------------------------------------------

    @SuppressWarnings("deprecation")
    private static List<ServerLevel> levels(MinecraftServer server) {
        return new ArrayList<>(server.forgeGetWorldMap().values());
    }

    /** A bridge with creation switched on and a world container of its own. */
    private static final class Worlds {
        final MinecraftServer server;
        final ErisGameBridge bridge;
        final Path container = temporary();
        private final ErisWorldLifecycle lifecycle;
        private final List<Object> listeners = new ArrayList<>();

        Worlds(GameTestHelper helper) {
            this.server = helper.getLevel().getServer();
            this.bridge = new ErisGameBridge(server, System.getLogger("eris-test"));
            this.lifecycle = lifecycle(bridge, container);
        }

        <E extends Event> void listen(Class<E> type, Consumer<E> listener) {
            NeoForge.EVENT_BUS.addListener(type, listener);
            listeners.add(listener);
        }

        WorldCreation create(WorldRequest request) {
            return lifecycle.create(request);
        }

        WorldBridge ready(WorldRequest request) {
            WorldCreation answer = create(request);
            if (answer instanceof WorldCreation.Ready ready) {
                return ready.world();
            }
            throw new GameTestAssertException(request.name() + ": " + answer);
        }

        ServerLevel find(String name) {
            return WorldCreateGameTests.find(server, name);
        }

        RuntimeLevel level(String name) {
            return (RuntimeLevel) find(name);
        }

        void discard(String name) {
            RuntimeLevels.discard(server, level(name), true);
        }

        void close() {
            listeners.forEach(NeoForge.EVENT_BUS::unregister);
            for (ServerLevel level : levels(server)) {
                if (level instanceof RuntimeLevel made) {
                    RuntimeLevels.discard(server, made, true);
                }
            }
            bridge.close();
            delete(container);
        }
    }

    private static void withWorlds(GameTestHelper helper, Consumer<Worlds> test) {
        Worlds worlds = new Worlds(helper);
        try {
            test.accept(worlds);
        } finally {
            worlds.close();
        }
    }

    private static ErisWorldLifecycle lifecycle(ErisGameBridge bridge, Path container) {
        return new ErisWorldLifecycle(
                bridge.server(), bridge.mcWorlds(), bridge.worldHooksImpl(), container, () -> true);
    }

    private static ServerLevel find(MinecraftServer server, String name) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().location().getPath().equals(name)) {
                return level;
            }
        }
        return null;
    }

    private static boolean isRuntime(Object level, String name) {
        return level instanceof RuntimeLevel made
                && made.dimension().location().getPath().equals(name);
    }

    private static WorldRequest request(
            String name, WorldEnvironment environment, long seed, boolean structures) {
        return new WorldRequest(
                name,
                "minecraft:" + name,
                environment,
                seed,
                WorldRequest.Terrain.NORMAL,
                "",
                structures,
                false,
                true);
    }

    /** A flat world, which costs almost nothing to make. */
    private static WorldRequest flat(String name) {
        return new WorldRequest(
                name,
                "minecraft:" + name,
                WorldEnvironment.NORMAL,
                SEED,
                WorldRequest.Terrain.FLAT,
                "",
                false,
                false,
                true);
    }

    private static WorldRequest keyed(String name, String key) {
        return new WorldRequest(
                name,
                key,
                WorldEnvironment.NORMAL,
                SEED,
                WorldRequest.Terrain.FLAT,
                "",
                false,
                false,
                true);
    }

    private static WorldCreation.Reason reason(WorldCreation answer) {
        return answer instanceof WorldCreation.Refused refused ? refused.reason() : null;
    }

    /** The noise terrain of one column of a level, from its own noise state. */
    private static String column(ServerLevel level) {
        var chunks = level.getChunkSource();
        var column = chunks.getGenerator().getBaseColumn(1000, 1000, level, chunks.randomState());
        StringBuilder out = new StringBuilder();
        for (int y = 0; y < 128; y++) {
            out.append(column.getBlock(y).getBlock().getDescriptionId()).append(';');
        }
        return out.toString();
    }

    private static String blocks(ServerLevel level) {
        ChunkAccess chunk = level.getChunk(6, 6);
        StringBuilder out = new StringBuilder();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                out.append(chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z));
                for (int y = 20; y < 100; y += 8) {
                    pos.set(96 + x, y, 96 + z);
                    out.append(chunk.getBlockState(pos).isAir() ? '.' : '#');
                }
            }
        }
        return out.toString();
    }

    private static CompoundTag read(Path file) {
        try {
            return NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static CompoundTag data(Path folder) {
        return read(folder.resolve("level.dat")).getCompound("Data");
    }

    private static void copy(Path from, Path to, String... files) {
        try {
            Files.createDirectories(to);
            for (String file : files) {
                Files.copy(from.resolve(file), to.resolve(file));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Path temporary() {
        try {
            return Files.createTempDirectory("eris-created");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void delete(Path path) {
        if (!Files.exists(path)) {
            return;
        }
        try (Stream<Path> files = Files.walk(path)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(file);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new GameTestAssertException(message);
        }
    }
}
