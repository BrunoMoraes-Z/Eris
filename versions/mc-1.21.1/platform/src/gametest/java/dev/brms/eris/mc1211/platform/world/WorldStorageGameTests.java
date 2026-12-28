// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.world;

import dev.brms.eris.bridge.WorldCreation;
import dev.brms.eris.bridge.WorldEnvironment;
import dev.brms.eris.bridge.WorldRequest;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

/**
 * ADR-068, track T1: the folder of a plugin world. Each case writes to disk, closes, opens again
 * with a request that asks for something else, and does it twice: what a world is made of must not
 * drift, because wrong terrain cannot be undone.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WorldStorageGameTests {

    private static final long SEED = 4_711_000_123L;
    private static final long GAME_TIME = 123_456L;
    private static final String FLAT =
            "{\"layers\":[{\"block\":\"minecraft:bedrock\",\"height\":1},"
                    + "{\"block\":\"minecraft:sandstone\",\"height\":7}],"
                    + "\"biome\":\"minecraft:desert\"}";

    private WorldStorageGameTests() {}

    @GameTest(template = "empty")
    public static void terrainSurvivesReloadOnEveryServer(GameTestHelper helper) {
        withContainer(container -> {
            int number = 0;
            for (ResourceKey<WorldPreset> main :
                    List.of(
                            WorldPresets.NORMAL,
                            WorldPresets.FLAT,
                            WorldPresets.AMPLIFIED,
                            WorldPresets.LARGE_BIOMES)) {
                Server server = new Server(helper, main);
                for (WorldRequest.Terrain terrain : WorldRequest.Terrain.values()) {
                    roundTrips(
                            server,
                            container,
                            "o" + number++,
                            WorldEnvironment.NORMAL,
                            terrain,
                            terrain == WorldRequest.Terrain.FLAT ? FLAT : "");
                }
                roundTrips(
                        server,
                        container,
                        "n" + number++,
                        WorldEnvironment.NETHER,
                        WorldRequest.Terrain.NORMAL,
                        "");
                roundTrips(
                        server,
                        container,
                        "e" + number++,
                        WorldEnvironment.THE_END,
                        WorldRequest.Terrain.FLAT,
                        "");
            }
        });
        helper.succeed();
    }

    /** A new world, then two reloads by a creator that only knows name, key and environment. */
    private static void roundTrips(
            Server server,
            Path container,
            String name,
            WorldEnvironment environment,
            WorldRequest.Terrain terrain,
            String settings) {
        String what = name + " " + server.main.location() + " " + environment + " " + terrain;
        WorldRequest first = request(name, environment, SEED, terrain, settings, false);
        ResourceKey<LevelStem> slot = slot(environment);
        boolean serverTerrain =
                environment != WorldEnvironment.NORMAL || terrain == WorldRequest.Terrain.NORMAL;

        String live;
        String written;
        try (PluginWorld world = server.open(container, first)) {
            LevelStem stem = world.stem();
            boolean usesServers =
                    serverTerrain
                            && (environment != WorldEnvironment.NORMAL
                                    || server.main == WorldPresets.NORMAL);
            check(
                    usesServers == (stem.generator() == server.stem(slot).generator()),
                    what + ": the server's generator is used only when it fits");
            if (serverTerrain) {
                check(
                        WorldStems.isVanillaDefault(stem, slot) || usesServers,
                        what + ": normal terrain");
            } else if (terrain == WorldRequest.Terrain.FLAT) {
                check(stem.generator() instanceof FlatLevelSource, what + ": flat");
                check(describe(server, stem).contains("sandstone"), what + ": own layers");
            } else {
                check(
                        ((NoiseBasedChunkGenerator) stem.generator())
                                .stable(
                                        terrain == WorldRequest.Terrain.AMPLIFIED
                                                ? NoiseGeneratorSettings.AMPLIFIED
                                                : NoiseGeneratorSettings.LARGE_BIOMES),
                        what + ": the asked noise settings");
            }
            live = describe(server, stem);
            check(world.save(), what + ": saved");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        written = generation(container.resolve(name));
        CompoundTag dimensions =
                data(container.resolve(name))
                        .getCompound("WorldGenSettings")
                        .getCompound("dimensions");
        check(
                dimensions.getAllKeys().size() == 3
                        && dimensions.getAllKeys().contains("minecraft:overworld")
                        && dimensions.getAllKeys().contains("minecraft:the_nether")
                        && dimensions.getAllKeys().contains("minecraft:the_end"),
                what + ": three dimensions, not " + dimensions.getAllKeys());
        // What is stored for server terrain is the vanilla preset, not the server's generator.
        if (serverTerrain) {
            check(
                    WorldStems.isVanillaDefault(
                            decode(server, dimensions.getCompound(slot.location().toString())),
                            slot),
                    what + ": the vanilla preset is stored");
        }

        WorldRequest other =
                request(name, environment, SEED + 1, WorldRequest.Terrain.NORMAL, "", true);
        for (int reload = 1; reload <= 2; reload++) {
            try (PluginWorld world = server.open(container, other)) {
                check(world.data().worldOptions().seed() == SEED, what + ": seed " + reload);
                check(
                        !world.data().worldOptions().generateStructures(),
                        what + ": structures " + reload);
                check(describe(server, world.stem()).equals(live), what + ": terrain " + reload);
                check(world.save(), what + ": saved " + reload);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            check(
                    generation(container.resolve(name)).equals(written),
                    what + ": the stored terrain changed at reload " + reload);
        }
    }

    @GameTest(template = "empty")
    public static void theMainWorldMayChangeItsType(GameTestHelper helper) {
        withContainer(container -> {
            Server normal = new Server(helper, WorldPresets.NORMAL);
            Server flat = new Server(helper, WorldPresets.FLAT);
            WorldRequest request = normal("arena", WorldEnvironment.NORMAL);
            saved(normal, container, request);
            try (PluginWorld world = flat.open(container, request)) {
                check(
                        !(world.stem().generator() instanceof FlatLevelSource),
                        "normal stays normal on a flat server");
                world.save();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            // As Paper leaves it: without the mark, told by its content.
            edit(container.resolve("arena"), data -> data.remove("ErisServerTerrain"));
            try (PluginWorld world = normal.open(container, request)) {
                check(
                        world.stem().generator() == normal.stem(LevelStem.OVERWORLD).generator(),
                        "server terrain again");
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void unreadableFoldersAreRefusedAndLeftAlone(GameTestHelper helper) {
        withContainer(container -> {
            Server server = new Server(helper, WorldPresets.NORMAL);
            Map<String, Consumer<Path>> damages = new LinkedHashMap<>();
            damages.put(
                    "garbage",
                    folder -> {
                        write(folder.resolve("level.dat"), "not nbt");
                        write(folder.resolve("level.dat_old"), "not nbt either");
                    });
            damages.put(
                    "newer", folder -> edit(folder, data -> data.putInt("DataVersion", 99_999)));
            damages.put(
                    "modgen",
                    folder ->
                            editStem(
                                    folder,
                                    stem ->
                                            stem.getCompound("generator")
                                                    .putString("type", "gone_mod:generator")));
            damages.put(
                    "nostem",
                    folder ->
                            edit(
                                    folder,
                                    data ->
                                            data.getCompound("WorldGenSettings")
                                                    .getCompound("dimensions")
                                                    .remove("minecraft:overworld")));
            damages.put(
                    "noseed",
                    folder ->
                            edit(
                                    folder,
                                    data -> data.getCompound("WorldGenSettings").remove("seed")));
            damages.put(
                    "nobiome",
                    folder ->
                            editStem(
                                    folder,
                                    stem ->
                                            stem.getCompound("generator")
                                                    .getCompound("settings")
                                                    .putString("biome", "gone_mod:biome")));
            damages.put(
                    "noblock",
                    folder ->
                            editStem(
                                    folder,
                                    stem ->
                                            stem.getCompound("generator")
                                                    .getCompound("settings")
                                                    .getList("layers", 10)
                                                    .getCompound(1)
                                                    .putString("block", "gone_mod:block")));
            damages.put(
                    "unnamedblock",
                    folder ->
                            editStem(
                                    folder,
                                    stem ->
                                            stem.getCompound("generator")
                                                    .getCompound("settings")
                                                    .getList("layers", 10)
                                                    .getCompound(1)
                                                    .remove("block")));
            damages.forEach((name, damage) -> {
                WorldRequest request =
                        request(
                                name,
                                WorldEnvironment.NORMAL,
                                SEED,
                                WorldRequest.Terrain.FLAT,
                                FLAT,
                                false);
                saved(server, container, request);
                Path folder = container.resolve(name);
                delete(folder.resolve("session.lock"));
                damage.accept(folder);
                Map<String, String> before = contents(folder);
                refused(server, container, request, WorldCreation.Reason.UNREADABLE);
                check(before.equals(contents(folder)), name + ": folder changed");
                delete(folder);
            });
        });
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theBackupIsUsedAndKept(GameTestHelper helper) {
        withContainer(container -> {
            Server server = new Server(helper, WorldPresets.NORMAL);
            for (String name : List.of("corrupt", "missing")) {
                WorldRequest request =
                        request(
                                name,
                                WorldEnvironment.NORMAL,
                                SEED,
                                WorldRequest.Terrain.FLAT,
                                FLAT,
                                false);
                saved(server, container, request);
                saved(server, container, request);
                Path folder = container.resolve(name);
                if (name.equals("corrupt")) {
                    write(folder.resolve("level.dat"), "torn");
                } else {
                    delete(folder.resolve("level.dat"));
                }
                try (PluginWorld world =
                        server.open(container, normal(name, WorldEnvironment.NORMAL))) {
                    check(world.stem().generator() instanceof FlatLevelSource, name);
                    check(world.data().worldOptions().seed() == SEED, name + ": seed");
                    check(world.save(), name + ": saved");
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                // Neither file is the torn one.
                data(folder);
                read(folder.resolve("level.dat_old"));
            }
        });
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void anotherDimensionsUnknownGeneratorIsKept(GameTestHelper helper) {
        withContainer(container -> {
            Server server = new Server(helper, WorldPresets.NORMAL);
            WorldRequest request = normal("imported", WorldEnvironment.NORMAL);
            saved(server, container, request);
            Path folder = container.resolve("imported");
            edit(
                    folder,
                    data -> {
                        CompoundTag dimensions =
                                data.getCompound("WorldGenSettings").getCompound("dimensions");
                        dimensions
                                .getCompound("minecraft:the_nether")
                                .getCompound("generator")
                                .putString("type", "gone_mod:generator");
                        dimensions.put(
                                "gone_mod:dim",
                                dimensions.getCompound("minecraft:the_nether").copy());
                    });
            saved(server, container, request);
            CompoundTag dimensions =
                    data(folder).getCompound("WorldGenSettings").getCompound("dimensions");
            check(dimensions.getAllKeys().size() == 3, "the mod's dimension is dropped");
            check(
                    dimensions
                            .getCompound("minecraft:the_nether")
                            .getCompound("generator")
                            .getString("type")
                            .equals("gone_mod:generator"),
                    "another slot is written back as it was");
        });
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void badFlatSettingsMakeNoWorld(GameTestHelper helper) {
        withContainer(container -> {
            Server server = new Server(helper, WorldPresets.NORMAL);
            for (String settings :
                    List.of(
                            "not json",
                            "{\"layers\":[{\"block\":\"gone_mod:x\",\"height\":1}]}",
                            "{\"layers\":[],\"biome\":\"gone_mod:biome\"}")) {
                refused(
                        server,
                        container,
                        request(
                                "bad",
                                WorldEnvironment.NORMAL,
                                SEED,
                                WorldRequest.Terrain.FLAT,
                                settings,
                                false),
                        WorldCreation.Reason.FAILED);
                check(!Files.exists(container.resolve("bad")), "no folder: " + settings);
            }
            for (String settings : List.of("", "{}")) {
                try (PluginWorld world =
                        server.open(
                                container,
                                request(
                                        "plain" + settings.length(),
                                        WorldEnvironment.NORMAL,
                                        SEED,
                                        WorldRequest.Terrain.FLAT,
                                        settings,
                                        false))) {
                    check(world.stem().generator() instanceof FlatLevelSource, "default");
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
            refused(
                    server,
                    container,
                    normal("c", WorldEnvironment.CUSTOM),
                    WorldCreation.Reason.FAILED);
            refused(
                    server,
                    container,
                    normal("mods", WorldEnvironment.NORMAL),
                    WorldCreation.Reason.NAME);
            refused(
                    server,
                    container,
                    new WorldRequest(
                            "k",
                            "Not A Key",
                            WorldEnvironment.NORMAL,
                            SEED,
                            WorldRequest.Terrain.NORMAL,
                            "",
                            true,
                            false,
                            true),
                    WorldCreation.Reason.NAME);
            check(!Files.exists(container.resolve("k")), "no folder for a bad key");
        });
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theFolderIsLaidOutAsPaperAndLocked(GameTestHelper helper) {
        withContainer(container -> {
            Server server = new Server(helper, WorldPresets.NORMAL);
            for (WorldEnvironment environment :
                    List.of(
                            WorldEnvironment.NORMAL,
                            WorldEnvironment.NETHER,
                            WorldEnvironment.THE_END)) {
                String name = "l_" + environment.ordinal();
                Path folder = container.toAbsolutePath().normalize().resolve(name);
                Path expected =
                        switch (environment) {
                            case NETHER -> folder.resolve("DIM-1");
                            case THE_END -> folder.resolve("DIM1");
                            default -> folder;
                        };
                WorldRequest request = normal(name, environment);
                try (PluginWorld world = server.open(container, request)) {
                    check(
                            world.access().getDimensionPath(world.key()).equals(expected),
                            name + ": " + world.access().getDimensionPath(Level.OVERWORLD));
                    check(Files.exists(folder.resolve("session.lock")), "locked");
                    refused(server, container, request, WorldCreation.Reason.LOCKED);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                // Closed: it opens again, and on Windows it can be deleted at once.
                saved(server, container, request);
                delete(folder);
                check(!Files.exists(folder), name + ": deleted");
            }
        });
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theWorldKeepsItsOwnSettings(GameTestHelper helper) {
        withContainer(container -> {
            Server server = new Server(helper, WorldPresets.NORMAL);
            GameRules.BooleanValue shared = server.rules.getRule(GameRules.RULE_KEEPINVENTORY);
            WorldRequest request = normal("own", WorldEnvironment.NORMAL);
            try (PluginWorld world = server.open(container, request)) {
                RuntimeLevelData data = world.data();
                check(data.getDifficulty() == Difficulty.EASY, "EASY, as on Paper");
                check(data.getGameTime() == GAME_TIME, "the server's game time");
                data.setGameTime(5);
                check(data.getGameTime() == GAME_TIME, "which a world does not move");
                data.setDayTime(18_000);
                data.setRaining(true);
                data.setSpawn(new BlockPos(7, 70, -9), 90);
                GameRules rules = data.getGameRules();
                check(!rules.getBoolean(GameRules.RULE_KEEPINVENTORY), "off");
                shared.set(true, null);
                check(rules.getBoolean(GameRules.RULE_KEEPINVENTORY), "follows");
                rules.getRule(GameRules.RULE_KEEPINVENTORY).set(false, null);
                check(rules.getBoolean(GameRules.RULE_KEEPINVENTORY), "write ignored");
                check(((SharedKeepInventoryRules) rules).warned(), "and reported");
                rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
                check(
                        server.rules.getBoolean(GameRules.RULE_DAYLIGHT),
                        "the server's rules are untouched");
                world.save();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            shared.set(false, null);
            try (PluginWorld world = server.open(container, request)) {
                RuntimeLevelData data = world.data();
                check(data.getDayTime() == 18_000, "day time");
                check(data.isRaining(), "weather");
                check(data.getSpawnPos().equals(new BlockPos(7, 70, -9)), "spawn");
                check(data.getSpawnAngle() == 90, "spawn angle");
                check(data.getDifficulty() == Difficulty.EASY, "difficulty");
                check(!data.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT), "rule");
                check(
                        !data.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY),
                        "the server's value, not the stored one");
                check(data.getGameTime() == GAME_TIME, "game time");
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            check(data(container.resolve("own")).getLong("Time") == GAME_TIME, "Time");
        });
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theRunningServerIsTheSourceOfSharedValues(GameTestHelper helper) {
        var minecraft = helper.getLevel().getServer();
        ServerContext context = ServerContext.of(minecraft);
        withContainer(container -> {
            WorldRequest request = normal("live", WorldEnvironment.NETHER);
            for (int run = 0; run < 2; run++) {
                try (PluginWorld world = PluginWorld.open(context, request, container, List.of())) {
                    check(
                            world.stem().generator()
                                    == minecraft
                                            .getLevel(Level.NETHER)
                                            .getChunkSource()
                                            .getGenerator(),
                            "the running nether's generator");
                    check(
                            world.data().getGameTime() == minecraft.overworld().getGameTime(),
                            "the server's game time");
                    check(
                            world.data().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)
                                    == minecraft
                                            .getGameRules()
                                            .getBoolean(GameRules.RULE_KEEPINVENTORY),
                            "the server's keepInventory");
                    check(world.save(), "saved");
                } catch (WorldRefusal | IOException e) {
                    throw new GameTestAssertException(e.toString());
                }
            }
        });
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void anOlderPlayerTagIsUpgraded(GameTestHelper helper) {
        withContainer(container -> {
            Server server = new Server(helper, WorldPresets.NORMAL);
            WorldRequest request = normal("old", WorldEnvironment.NORMAL);
            saved(server, container, request);
            Path folder = container.resolve("old");
            edit(
                    folder,
                    data -> {
                        // 1.20.4: item stacks still had Count.
                        data.putInt("DataVersion", 3700);
                        CompoundTag item = new CompoundTag();
                        item.putByte("Slot", (byte) 0);
                        item.putString("id", "minecraft:stone");
                        item.putByte("Count", (byte) 3);
                        ListTag inventory = new ListTag();
                        inventory.add(item);
                        CompoundTag player = new CompoundTag();
                        player.put("Inventory", inventory);
                        data.put("Player", player);
                    });
            saved(server, container, request);
            CompoundTag item =
                    data(folder).getCompound("Player").getList("Inventory", 10).getCompound(0);
            check(item.getInt("count") == 3 && !item.contains("Count"), "upgraded: " + item);
        });
        helper.succeed();
    }

    /** As after a crash before the first save: the options of a new world are on disk. */
    @GameTest(template = "empty")
    public static void aNewWorldIsOnDiskBeforeItIsSaved(GameTestHelper helper) {
        withContainer(container -> {
            Server server = new Server(helper, WorldPresets.NORMAL);
            String live;
            try (PluginWorld world =
                    server.open(
                            container,
                            request(
                                    "crash",
                                    WorldEnvironment.NORMAL,
                                    SEED,
                                    WorldRequest.Terrain.FLAT,
                                    FLAT,
                                    false))) {
                live = describe(server, world.stem());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            WorldRequest other =
                    request(
                            "crash",
                            WorldEnvironment.NORMAL,
                            SEED + 1,
                            WorldRequest.Terrain.NORMAL,
                            "",
                            true);
            try (PluginWorld world = server.open(container, other)) {
                check(describe(server, world.stem()).equals(live), "the same layers");
                check(world.data().worldOptions().seed() == SEED, "seed");
                check(!world.data().worldOptions().generateStructures(), "structures");
                check(!world.data().isInitialized(), "still needs its spawn");
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void unknownDataKeysSurviveASave(GameTestHelper helper) {
        withContainer(container -> {
            Server server = new Server(helper, WorldPresets.NORMAL);
            WorldRequest request = normal("paper", WorldEnvironment.NORMAL);
            saved(server, container, request);
            Path folder = container.resolve("paper");
            edit(
                    folder,
                    data -> {
                        data.putString("Bukkit.Version", "Paper");
                        CompoundTag other = new CompoundTag();
                        other.putInt("kept", 7);
                        data.put("gone_mod:data", other);
                        data.put("removed_features", new ListTag());
                    });
            saved(server, container, request);
            saved(server, container, request);
            CompoundTag data = data(folder);
            check(data.getString("Bukkit.Version").equals("Paper"), "a foreign key");
            check(data.getCompound("gone_mod:data").getInt("kept") == 7, "a mod's compound");
            check(!data.contains("removed_features"), "the game's own empty key stays away");
        });
        helper.succeed();
    }

    /** A creation that never finished leaves options that a second request does not replace. */
    @GameTest(template = "empty")
    public static void anUnfinishedWorldReportsThatItsStoredOptionsWin(GameTestHelper helper) {
        List<String> warnings = new ArrayList<>();
        Logger root = (Logger) LogManager.getLogger("eris");
        AbstractAppender appender =
                new AbstractAppender("eris-test", null, null, true, Property.EMPTY_ARRAY) {
                    @Override
                    public void append(LogEvent event) {
                        warnings.add(event.getMessage().getFormattedMessage());
                    }
                };
        appender.start();
        root.addAppender(appender);
        try {
            withContainer(container -> {
                Server server = new Server(helper, WorldPresets.NORMAL);
                WorldRequest first = normal("half", WorldEnvironment.NORMAL);
                saved(server, container, first);
                saved(server, container, first);
                check(
                        warnings.stream().noneMatch(w -> w.contains("unfinished")),
                        "the same request is not reported");
                WorldRequest other =
                        request(
                                "half",
                                WorldEnvironment.NORMAL,
                                SEED + 1,
                                WorldRequest.Terrain.FLAT,
                                FLAT,
                                true);
                try (PluginWorld world = server.open(container, other)) {
                    check(world.data().worldOptions().seed() == SEED, "the stored seed");
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                check(
                        warnings.stream().filter(w -> w.contains("unfinished")).count() == 1,
                        "reported once: " + warnings);
            });
        } finally {
            root.removeAppender(appender);
        }
        helper.succeed();
    }

    // --- helpers -----------------------------------------------------------------------------

    /** A server whose main world has the given type, with generators of its own. */
    private static final class Server {
        final ResourceKey<WorldPreset> main;
        final GameRules rules = new GameRules();
        private final Map<ResourceKey<LevelStem>, LevelStem> stems = new LinkedHashMap<>();
        private final ServerContext context;

        Server(GameTestHelper helper, ResourceKey<WorldPreset> main) {
            this.main = main;
            ServerContext real = ServerContext.of(helper.getLevel().getServer());
            var registries = real.registries();
            for (ResourceKey<LevelStem> slot :
                    List.of(LevelStem.OVERWORLD, LevelStem.NETHER, LevelStem.END)) {
                ResourceKey<WorldPreset> preset =
                        slot == LevelStem.OVERWORLD ? main : WorldPresets.NORMAL;
                LevelStem stem = WorldStems.preset(registries, preset, slot);
                try {
                    // A generator of its own, so that its use can be told from the preset's.
                    stems.put(
                            slot,
                            WorldStems.decode(registries, WorldStems.encode(registries, stem)));
                } catch (WorldRefusal e) {
                    throw new IllegalStateException(e);
                }
            }
            LongSupplier time = () -> GAME_TIME;
            this.context =
                    new ServerContext(
                            registries,
                            key -> Optional.ofNullable(stems.get(key)),
                            () -> rules,
                            time,
                            real.dataConfiguration(),
                            real.gameType());
        }

        LevelStem stem(ResourceKey<LevelStem> slot) {
            return stems.get(slot);
        }

        PluginWorld open(Path container, WorldRequest request) {
            try {
                return PluginWorld.open(context, request, container, List.of());
            } catch (WorldRefusal e) {
                e.printStackTrace();
                throw new GameTestAssertException(request.name() + ": " + e.getMessage());
            }
        }
    }

    /** Everything that decides the terrain: the stored form and a few columns of blocks. */
    private static String describe(Server server, LevelStem stem) {
        var registries = server.context.registries();
        StringBuilder out = new StringBuilder();
        try {
            out.append(WorldStems.encode(registries, stem));
        } catch (WorldRefusal e) {
            throw new IllegalStateException(e);
        }
        LevelHeightAccessor height =
                LevelHeightAccessor.create(
                        stem.type().value().minY(), stem.type().value().height());
        RandomState random =
                stem.generator() instanceof NoiseBasedChunkGenerator noise
                        ? RandomState.create(
                                noise.generatorSettings().value(),
                                registries.lookupOrThrow(Registries.NOISE),
                                SEED)
                        : RandomState.create(
                                NoiseGeneratorSettings.dummy(),
                                registries.lookupOrThrow(Registries.NOISE),
                                SEED);
        for (int at : new int[] {0, 777, -3210}) {
            NoiseColumn column = stem.generator().getBaseColumn(at, -at, height, random);
            int[] ids = new int[height.getHeight()];
            for (int y = 0; y < ids.length; y++) {
                ids[y] =
                        net.minecraft.world.level.block.Block.getId(
                                column.getBlock(height.getMinBuildHeight() + y));
            }
            out.append(Arrays.toString(ids));
        }
        return out.toString();
    }

    private static LevelStem decode(Server server, CompoundTag tag) {
        try {
            return WorldStems.decode(server.context.registries(), tag);
        } catch (WorldRefusal e) {
            throw new IllegalStateException(e);
        }
    }

    private static ResourceKey<LevelStem> slot(WorldEnvironment environment) {
        try {
            return WorldStems.slot(environment);
        } catch (WorldRefusal e) {
            throw new IllegalStateException(e);
        }
    }

    private static WorldRequest normal(String name, WorldEnvironment environment) {
        return request(name, environment, SEED, WorldRequest.Terrain.NORMAL, "", true);
    }

    private static WorldRequest request(
            String name,
            WorldEnvironment environment,
            long seed,
            WorldRequest.Terrain terrain,
            String settings,
            boolean structures) {
        return new WorldRequest(
                name,
                "minecraft:" + name,
                environment,
                seed,
                terrain,
                settings,
                structures,
                false,
                true);
    }

    private static void saved(Server server, Path container, WorldRequest request) {
        try (PluginWorld world = server.open(container, request)) {
            check(world.save(), request.name() + ": saved");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void refused(
            Server server, Path container, WorldRequest request, WorldCreation.Reason reason) {
        try (PluginWorld world = PluginWorld.open(server.context, request, container, List.of())) {
            throw new GameTestAssertException(request.name() + " was opened: " + world.key());
        } catch (WorldRefusal e) {
            check(e.reason() == reason, request.name() + ": " + e.reason() + " " + e.getMessage());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new GameTestAssertException(message);
        }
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

    private static String generation(Path folder) {
        return data(folder).getCompound("WorldGenSettings").toString();
    }

    private static void edit(Path folder, Consumer<CompoundTag> change) {
        CompoundTag root = read(folder.resolve("level.dat"));
        change.accept(root.getCompound("Data"));
        try {
            NbtIo.writeCompressed(root, folder.resolve("level.dat"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void editStem(Path folder, Consumer<CompoundTag> change) {
        edit(
                folder,
                data ->
                        change.accept(
                                data.getCompound("WorldGenSettings")
                                        .getCompound("dimensions")
                                        .getCompound("minecraft:overworld")));
    }

    private static void write(Path file, String text) {
        try {
            Files.writeString(file, text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Map<String, String> contents(Path folder) {
        Map<String, String> out = new LinkedHashMap<>();
        try (Stream<Path> files = Files.walk(folder)) {
            for (Path file : files.filter(Files::isRegularFile).sorted().toList()) {
                out.put(
                        folder.relativize(file).toString(),
                        Arrays.toString(Files.readAllBytes(file)));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out;
    }

    private static void delete(Path path) {
        if (!Files.exists(path)) {
            return;
        }
        try (Stream<Path> files = Files.walk(path)) {
            for (Path file : new ArrayList<>(files.sorted(Comparator.reverseOrder()).toList())) {
                Files.delete(file);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void withContainer(Consumer<Path> test) {
        try {
            Path container = Files.createTempDirectory("eris-worlds");
            test.accept(container);
            delete(container);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
