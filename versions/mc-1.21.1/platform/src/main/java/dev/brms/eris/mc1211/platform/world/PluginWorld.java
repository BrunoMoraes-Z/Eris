// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.world;

import com.mojang.serialization.Lifecycle;
import dev.brms.eris.bridge.WorldCreation;
import dev.brms.eris.bridge.WorldEnvironment;
import dev.brms.eris.bridge.WorldRequest;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.neoforged.neoforge.common.CommonHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The opened folder of a plugin world: its lock, its level data and the terrain it runs (ADR-068
 * sections 3 and 4). No level is built here.
 *
 * <p>A new world's {@code level.dat} is written before {@link #open} returns.
 *
 * <p>The stored terrain is kept as it was read and written back unchanged, so that what runs never
 * changes what is on disk. {@code level.dat} always names the three vanilla dimensions, with this
 * world's terrain in the place of its environment, and none of the server's other dimensions.
 */
public final class PluginWorld implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger("eris");

    /**
     * The keys of {@code Data} that the game or Eris leaves out on purpose when it has nothing to
     * say. Every other stored key it does not write is someone else's and is kept.
     */
    private static final Set<String> OMITTED_ON_PURPOSE =
            Set.of(
                    "Player",
                    "CustomBossEvents",
                    "WanderingTraderId",
                    "removed_features",
                    "enabled_features",
                    "DataPacks",
                    "ErisServerTerrain");

    /** Present, with the environment, when the world runs the server's own terrain. */
    static final String SERVER_TERRAIN = "ErisServerTerrain";

    private static final String GEN = "WorldGenSettings";

    private final ResourceKey<Level> key;
    private final WorldEnvironment environment;
    private final ServerContext server;
    private final RuntimeStorageAccess access;
    private final RuntimeLevelData data;
    private final LevelStem stem;
    private final CompoundTag genSettings;
    private final boolean serverTerrain;
    // The Data of the level.dat that was read; empty for a new world.
    private final CompoundTag stored;
    private boolean closed;

    private PluginWorld(
            ResourceKey<Level> key,
            WorldEnvironment environment,
            ServerContext server,
            RuntimeStorageAccess access,
            Prepared prepared,
            RuntimeLevelData data) {
        this.key = key;
        this.environment = environment;
        this.server = server;
        this.access = access;
        this.data = data;
        this.stem = prepared.live;
        this.genSettings = prepared.genSettings;
        this.serverTerrain = prepared.serverTerrain;
        this.stored = prepared.stored.map(LevelDatFile.Stored::data).orElseGet(CompoundTag::new);
    }

    /** What was decided from the request and the folder, before anything was written. */
    private record Prepared(
            Optional<LevelDatFile.Stored> stored,
            CompoundTag genSettings,
            WorldOptions options,
            LevelStem live,
            boolean serverTerrain) {}

    /**
     * Opens or makes the folder {@code <container>/<name>}. For a folder with a {@code level.dat},
     * its seed, structures flag and terrain win over the request. A refusal leaves every file of
     * the folder as it was.
     *
     * @param loadedFolders the folders of every loaded world
     */
    public static PluginWorld open(
            ServerContext server,
            WorldRequest request,
            Path container,
            Collection<Path> loadedFolders)
            throws WorldRefusal {
        try {
            Path folder = WorldNameRules.folder(request.name(), container, loadedFolders);
            ResourceLocation id = ResourceLocation.tryParse(request.key());
            if (id == null || id.getPath().isEmpty()) {
                throw new WorldRefusal(
                        WorldCreation.Reason.NAME, "Not a world key: " + request.key());
            }
            Prepared prepared = prepare(server, request, folder);
            // Built before the folder is touched: opening it and restoring a backup come last.
            RuntimeLevelData data = levelData(server, request, prepared);
            RuntimeStorageAccess access =
                    RuntimeStorageAccess.open(
                            container.toAbsolutePath().normalize(),
                            request.name(),
                            folder,
                            request.environment());
            boolean done = false;
            try {
                if (prepared.stored.map(LevelDatFile.Stored::fromBackup).orElse(false)
                        && !access.restoreLevelDataFromOld()) {
                    throw new WorldRefusal(
                            WorldCreation.Reason.UNREADABLE,
                            "The backup of " + folder + " cannot be restored");
                }
                PluginWorld world =
                        new PluginWorld(
                                ResourceKey.create(Registries.DIMENSION, id),
                                request.environment(),
                                server,
                                access,
                                prepared,
                                data);
                // A new world's options are on disk before anything can be generated in it: a
                // folder with chunks and no level.dat would be read back with other terrain.
                if (prepared.stored.isEmpty() && !world.save()) {
                    throw new WorldRefusal(
                            WorldCreation.Reason.FAILED,
                            "The level.dat of " + folder + " cannot be written");
                }
                done = true;
                return world;
            } finally {
                if (!done) {
                    access.safeClose();
                }
            }
        } catch (WorldRefusal refusal) {
            if (refusal.reason() == WorldCreation.Reason.UNREADABLE) {
                LOGGER.warn("The world {} is not loaded: {}", request.name(), refusal.getMessage());
            }
            throw refusal;
        } catch (RuntimeException e) {
            throw new WorldRefusal(
                    WorldCreation.Reason.FAILED,
                    "The world " + request.name() + " cannot be opened",
                    e);
        }
    }

    private static Prepared prepare(ServerContext server, WorldRequest request, Path folder)
            throws WorldRefusal {
        ResourceKey<LevelStem> slot = WorldStems.slot(request.environment());
        Optional<LevelDatFile.Stored> stored = LevelDatFile.read(folder);
        CompoundTag genSettings;
        CompoundTag dimensions;
        LevelStem storedStem;
        boolean serverTerrain;
        long seed;
        boolean structures;
        boolean bonusChest = false;
        if (stored.isPresent()) {
            CompoundTag data = stored.get().data();
            genSettings = data.getCompound(GEN).copy();
            dimensions = genSettings.getCompound("dimensions");
            String own = slot.location().toString();
            if (!genSettings.contains("seed", Tag.TAG_ANY_NUMERIC)
                    || !dimensions.contains(own, Tag.TAG_COMPOUND)) {
                throw new WorldRefusal(
                        WorldCreation.Reason.UNREADABLE,
                        "The level.dat of " + folder + " has no seed or no terrain for " + own);
            }
            seed = genSettings.getLong("seed");
            structures =
                    !genSettings.contains("generate_features")
                            || genSettings.getBoolean("generate_features");
            bonusChest = genSettings.getBoolean("bonus_chest");
            storedStem = WorldStems.decode(server.registries(), dimensions.getCompound(own));
            serverTerrain =
                    request.environment().name().equals(data.getString(SERVER_TERRAIN))
                            || WorldStems.isVanillaDefault(storedStem, slot);
            // Never finished: whoever asks again may ask for something else.
            if (data.contains("initialized")
                    && !data.getBoolean("initialized")
                    && (seed != request.seed()
                            || structures != request.structures()
                            || data.getBoolean("hardcore") != request.hardcore()
                            || serverTerrain != WorldStems.asksServerTerrain(request)
                            || !serverTerrain
                                    && !asRequested(
                                            server, request, dimensions.getCompound(own)))) {
                LOGGER.warn(
                        "The world {} was left unfinished by an earlier creation. The seed,"
                                + " structures, hardcore and terrain stored in its level.dat are"
                                + " used, not the requested ones. Delete {} to use the requested"
                                + " ones.",
                        request.name(),
                        folder);
            }
        } else {
            seed = request.seed();
            structures = request.structures();
            genSettings = new CompoundTag();
            genSettings.putLong("seed", seed);
            genSettings.putBoolean("generate_features", structures);
            genSettings.putBoolean("bonus_chest", false);
            dimensions = new CompoundTag();
            CompoundTag made =
                    WorldStems.encode(
                            server.registries(),
                            WorldStems.requested(server.registries(), request));
            // The first run takes the same path as every reload: what is stored, decoded.
            storedStem = WorldStems.decode(server.registries(), made);
            serverTerrain = WorldStems.asksServerTerrain(request);
            dimensions.put(slot.location().toString(), made);
        }
        CompoundTag three = new CompoundTag();
        for (ResourceKey<LevelStem> vanilla :
                List.of(LevelStem.OVERWORLD, LevelStem.NETHER, LevelStem.END)) {
            String name = vanilla.location().toString();
            CompoundTag kept = dimensions.getCompound(name);
            three.put(
                    name,
                    kept.isEmpty()
                            ? WorldStems.encode(
                                    server.registries(),
                                    WorldStems.preset(
                                            server.registries(), WorldPresets.NORMAL, vanilla))
                            : kept.copy());
        }
        genSettings.put("dimensions", three);
        LevelStem live =
                serverTerrain
                        ? WorldStems.serverTerrain(server, slot)
                        : WorldStems.ready(storedStem);
        return new Prepared(
                stored,
                genSettings,
                new WorldOptions(seed, structures, bonusChest),
                live,
                serverTerrain);
    }

    private static boolean asRequested(
            ServerContext server, WorldRequest request, CompoundTag stored) {
        try {
            return WorldStems.encode(
                            server.registries(), WorldStems.requested(server.registries(), request))
                    .equals(stored);
        } catch (WorldRefusal e) {
            return false;
        }
    }

    // The game's only constructors of level data take its deprecated world property.
    @SuppressWarnings("deprecation")
    private static RuntimeLevelData levelData(
            ServerContext server, WorldRequest request, Prepared prepared) {
        PrimaryLevelData.SpecialWorldProperty special =
                prepared.live.generator() instanceof FlatLevelSource
                        ? PrimaryLevelData.SpecialWorldProperty.FLAT
                        : PrimaryLevelData.SpecialWorldProperty.NONE;
        PrimaryLevelData primary;
        LevelSettings read;
        if (prepared.stored.isPresent()) {
            var dynamic =
                    new com.mojang.serialization.Dynamic<>(
                            NbtOps.INSTANCE, (Tag) prepared.stored.get().data());
            read = LevelSettings.parse(dynamic, server.dataConfiguration());
            primary =
                    PrimaryLevelData.parse(
                            dynamic, read, special, prepared.options, Lifecycle.stable());
        } else {
            read =
                    new LevelSettings(
                            request.name(),
                            server.gameType(),
                            request.hardcore(),
                            Difficulty.EASY,
                            false,
                            new GameRules(),
                            server.dataConfiguration());
            primary = new PrimaryLevelData(read, prepared.options, special, Lifecycle.stable());
        }
        primary.settings =
                new LevelSettings(
                        request.name(),
                        read.gameType(),
                        read.hardcore(),
                        read.difficulty(),
                        read.allowCommands(),
                        new SharedKeepInventoryRules(
                                request.name(), read.gameRules(), server.gameRules()),
                        server.dataConfiguration(),
                        read.getLifecycle());
        return new RuntimeLevelData(primary, server.gameTime());
    }

    /**
     * Writes {@code level.dat}. A failure is logged, as the game logs one for the main world, and
     * leaves the previous file.
     */
    public boolean save() {
        if (closed) {
            return false;
        }
        try {
            PrimaryLevelData primary = data.primary();
            primary.setGameTime(data.getGameTime());
            primary.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY);
            CompoundTag tag = primary.createTag(server.registries(), null);
            // The game's own tag names every dimension of the server, with their terrain.
            tag.put(GEN, genSettings.copy());
            if (serverTerrain) {
                tag.putString(SERVER_TERRAIN, environment.name());
            }
            for (String key : stored.getAllKeys()) {
                if (!tag.contains(key) && !OMITTED_ON_PURPOSE.contains(key)) {
                    tag.put(key, stored.get(key).copy());
                }
            }
            CompoundTag root = new CompoundTag();
            root.put("Data", tag);
            CommonHooks.writeAdditionalLevelSaveData(primary, root);
            LevelDatFile.write(access.folder(), root);
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.error("Failed to save the level.dat of the world {}", access.getLevelId(), e);
            return false;
        }
    }

    public ResourceKey<Level> key() {
        return key;
    }

    public WorldEnvironment environment() {
        return environment;
    }

    public RuntimeStorageAccess access() {
        return access;
    }

    public RuntimeLevelData data() {
        return data;
    }

    /** The dimension type and the generator the level runs; not necessarily what is stored. */
    public LevelStem stem() {
        return stem;
    }

    /** Releases the folder. It does not save. */
    @Override
    public void close() throws IOException {
        closed = true;
        access.close();
    }
}
