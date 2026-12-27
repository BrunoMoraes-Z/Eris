// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.craftbukkit.regen;

import java.io.IOException;
import java.time.Duration;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.CraftServer;

/**
 * The calls of the edited WorldEdit adapter that Paper has and NeoForge does not (ADR-059 decision
 * 6). Only the edit of {@code WorldEditRegen} points at this class.
 */
public final class RegenShims {

    /**
     * The most chunks {@code //regen} generates at once. The server stands still while it does: see
     * ADR-059, "Track F as built", for the measurement.
     */
    public static final int MAX_CHUNKS = 400;

    /**
     * How long the wait for the generation feeds the watchdog. A wait that never ends is a hang of
     * the server, which the watchdog must still catch, {@code max-tick-time} after this.
     */
    static final long FEED_LIMIT_NANOS = Duration.ofMinutes(5).toNanos();

    // Server thread only: WorldEdit runs //regen and its wait on it.
    private static boolean generating;
    private static long startedAt;

    private RegenShims() {}

    /**
     * Called on every poll of WorldEdit's wait for the generated chunks: keeps the watchdog from
     * taking a legal {@code //regen} for a hang, for at most {@link #FEED_LIMIT_NANOS}.
     */
    public static void feedWatchdog() {
        feed(System.nanoTime(), RegenShims::tickServer);
    }

    static void begin(long now) {
        generating = true;
        startedAt = now;
    }

    static void end() {
        generating = false;
    }

    static void feed(long now, Runnable tick) {
        if (generating && now - startedAt < FEED_LIMIT_NANOS) {
            tick.run();
        }
    }

    private static void tickServer() {
        if (Bukkit.getServer() instanceof CraftServer server) {
            server.erisTickWatchdog();
        }
    }

    /**
     * Refuses a selection whose bounding box spans more than {@link #MAX_CHUNKS} chunks, before
     * anything is built. Arguments are block coordinates.
     */
    public static void checkSize(int minX, int maxX, int minZ, int maxZ) {
        long chunks =
                (long) ((maxX >> 4) - (minX >> 4) + 1) * (long) ((maxZ >> 4) - (minZ >> 4) + 1);
        if (chunks > MAX_CHUNKS) {
            throw new IllegalStateException(
                    "//regen refused: the selection spans "
                            + chunks
                            + " chunks and Eris regenerates at most "
                            + MAX_CHUNKS
                            + " at once, because the server stands still meanwhile. Select a"
                            + " smaller area.");
        }
    }

    /** Paper's {@code createAccess(String, ResourceKey)}: NeoForge's has no dimension argument. */
    public static LevelStorageSource.LevelStorageAccess createAccess(
            LevelStorageSource source, String name, ResourceKey<?> dimension) throws IOException {
        // The first thing a doRegen does with its level: the watchdog clock of its wait starts
        // here.
        begin(System.nanoTime());
        return source.createAccess(name);
    }

    /**
     * Paper's {@code close(false)}: closes the light engine and the chunk map and saves nothing,
     * then drops the fake players mods made for the level.
     *
     * @param save ignored: the level is temporary
     */
    public static void close(ServerChunkCache chunks, boolean save) throws IOException {
        end();
        try {
            chunks.getLightEngine().close();
            chunks.chunkMap.close();
        } finally {
            FakePlayerFactory.unloadLevel((ServerLevel) chunks.getLevel());
        }
    }
}
