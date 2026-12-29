// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.world;

import dev.brms.eris.bridge.WorldRequest;
import it.unimi.dsi.fastutil.longs.LongIterator;
import java.io.IOException;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.Util;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ForcedChunksSavedData;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.world.chunk.ForcedChunkManager;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Builds and discards the level of a plugin world (ADR-068 section 6). Server thread only. The
 * server's map of levels is written here and nowhere else, through NeoForge's two methods for it.
 */
public final class RuntimeLevels {

    private static final Logger LOGGER = LoggerFactory.getLogger("eris");

    /** How long discarding a level may wait for its chunks before closing it anyway. */
    private static final long DRAIN_MILLIS = 10_000;

    private static final long DRAIN_SLICE_MILLIS = 50;

    /** What the caller does at the two points where plugins and the bridge take part. */
    public interface Creation {
        /** The level is in the server's map and no mod has been told of it. */
        void registered(RuntimeLevel level);

        /** The level has its spawn and its tickets; nothing after this can fail. */
        void ready(RuntimeLevel level);
    }

    private RuntimeLevels() {}

    /**
     * Builds the level of an opened world and brings it up as the server does its own: {@link
     * Creation#registered}, {@code LevelEvent.Load}, the initial spawn of a new world, forced
     * chunks, spawn switches and spawn ticket, then {@link Creation#ready}. Spawn chunks load over
     * the next ticks.
     *
     * <p>Whatever is thrown on the way, the level is discarded and {@code world} closed before it
     * reaches the caller. The folder stays.
     */
    public static RuntimeLevel create(
            MinecraftServer server, PluginWorld world, WorldRequest request, Creation steps) {
        RuntimeLevel level = null;
        boolean loadPosted = false;
        boolean done = false;
        long start = Util.getNanos();
        try {
            RuntimeLevelData data = world.data();
            if (!request.keepSpawnLoaded()) {
                // As Paper: the world's own rule, so that it is remembered with the world.
                data.getGameRules().getRule(GameRules.RULE_SPAWN_CHUNK_RADIUS).set(0, null);
            }
            level = new RuntimeLevel(server, world);
            feed(server);
            level.getWorldBorder().applySettings(data.getWorldBorder());
            worlds(server).put(world.key(), level);
            markDirty(server);
            steps.registered(level);
            loadPosted = true;
            NeoForge.EVENT_BUS.post(new LevelEvent.Load(level));
            feed(server);
            if (!data.isInitialized()) {
                initialSpawn(server, level, data);
                data.setInitialized(true);
                feed(server);
            }
            restoreForcedChunks(level);
            level.setSpawnSettings(spawnsMonsters(server, level), server.isSpawningAnimals());
            level.setDefaultSpawnPos(data.getSpawnPos(), data.getSpawnAngle());
            // Written only now: an unfinished world stays marked as one, and gets its spawn anew.
            level.saveLevelDat();
            level.created();
            steps.ready(level);
            done = true;
            LOGGER.info(
                    "Created the world {} in {} ms",
                    request.name(),
                    (Util.getNanos() - start) / 1_000_000L);
            return level;
        } finally {
            if (!done) {
                if (level == null) {
                    close(world, request.name());
                } else {
                    discard(server, level, loadPosted);
                }
            }
        }
    }

    // NeoForge's methods for a level added while the server runs; deprecated as internal. The map
    // is never replaced by a copy: mods write to it too.
    @SuppressWarnings("deprecation")
    private static Map<ResourceKey<Level>, ServerLevel> worlds(MinecraftServer server) {
        return server.forgeGetWorldMap();
    }

    // Has the tick loop take the levels of the map anew.
    @SuppressWarnings("deprecation")
    private static void markDirty(MinecraftServer server) {
        server.markWorldsDirty();
    }

    /**
     * The game's own search, which asks mods first (LevelEvent.CreateSpawnPosition) and may
     * generate many chunks in one call. Each chunk it completes is posted on the server thread and
     * feeds the watchdog.
     */
    private static void initialSpawn(
            MinecraftServer server, RuntimeLevel level, RuntimeLevelData data) {
        Consumer<ChunkEvent.Load> progress =
                event -> {
                    if (event.getLevel() == level && server.isSameThread()) {
                        feed(server);
                    }
                };
        NeoForge.EVENT_BUS.addListener(ChunkEvent.Load.class, progress);
        try {
            MinecraftServer.setInitialSpawn(
                    level, data, data.worldOptions().generateBonusChest(), false);
        } finally {
            NeoForge.EVENT_BUS.unregister(progress);
        }
    }

    private static boolean spawnsMonsters(MinecraftServer server, RuntimeLevel level) {
        return level.getDifficulty() != Difficulty.PEACEFUL
                && (!(server instanceof DedicatedServer dedicated)
                        || dedicated.getProperties().spawnMonsters);
    }

    /** As {@code MinecraftServer#prepareLevels} does for the levels of the start. */
    private static void restoreForcedChunks(RuntimeLevel level) {
        ForcedChunksSavedData forced =
                level.getDataStorage().get(ForcedChunksSavedData.factory(), "chunks");
        if (forced == null) {
            return;
        }
        for (LongIterator chunks = forced.getChunks().iterator(); chunks.hasNext(); ) {
            level.getChunkSource().updateChunkForced(new ChunkPos(chunks.nextLong()), true);
        }
        ForcedChunkManager.reinstatePersistentChunks(level, forced);
    }

    /** The server stands still while a world is made: the watchdog measures from this time. */
    private static void feed(MinecraftServer server) {
        server.nextTickTimeNanos = Util.getNanos();
    }

    /**
     * Takes a level that will not be used out of the server: its chunks are unloaded as at a stop,
     * so that mods hear of each, {@code LevelEvent.Unload} is posted if {@code Load} was, then it
     * leaves the map and is closed with its folder. No step can keep the next from running.
     */
    public static void discard(MinecraftServer server, RuntimeLevel level, boolean loadPosted) {
        String name = level.dimension().location().toString();
        level.startUnloading();
        try {
            drain(server, level);
        } catch (Throwable t) {
            failed("unload the chunks of", name, t);
        }
        if (loadPosted) {
            try {
                NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
            } catch (Throwable t) {
                failed("tell the mods of the unload of", name, t);
            }
        }
        worlds(server).remove(level.dimension(), level);
        markDirty(server);
        try {
            level.close();
        } catch (Throwable t) {
            failed("close", name, t);
        }
    }

    private static void drain(MinecraftServer server, RuntimeLevel level) {
        level.noSave = false;
        var chunks = level.getChunkSource();
        long deadline = System.nanoTime() + DRAIN_MILLIS * 1_000_000L;
        while (chunks.chunkMap.hasWork() && System.nanoTime() - deadline < 0) {
            long slice = System.nanoTime() + DRAIN_SLICE_MILLIS * 1_000_000L;
            chunks.removeTicketsOnClosing();
            chunks.tick(() -> System.nanoTime() - slice < 0, false);
            // A slice of its own: unloads that are not ready queue themselves again and use up the
            // first, as in ServerStopMixin.
            long poll = System.nanoTime() + DRAIN_SLICE_MILLIS * 1_000_000L;
            while (System.nanoTime() - poll < 0 && chunks.pollTask()) {
                // The chunk system's own queued tasks, which release what a chunk still holds.
            }
            feed(server);
        }
        if (chunks.chunkMap.hasWork()) {
            LOGGER.warn("The chunks of {} did not finish in time", level.dimension().location());
        }
    }

    private static void close(PluginWorld world, String name) {
        try {
            world.close();
        } catch (IOException e) {
            failed("release the folder of", name, e);
        }
    }

    private static void failed(String step, String name, Throwable t) {
        LOGGER.error("Failed to {} the world {}", step, name, t);
    }
}
