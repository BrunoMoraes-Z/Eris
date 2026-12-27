// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.craftbukkit.regen;

import java.io.IOException;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

/**
 * The calls of the edited WorldEdit adapter that Paper has and NeoForge does not (ADR-059 decision
 * 6). Only the edit of {@code WorldEditRegen} points at this class.
 */
public final class RegenShims {

    /**
     * The most chunks {@code //regen} generates at once. The server stands still while it does and
     * the wait does not feed the watchdog: see ADR-059, "Track F as built", for the measurement.
     */
    public static final int MAX_CHUNKS = 256;

    private RegenShims() {}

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
        return source.createAccess(name);
    }

    /**
     * Paper's {@code close(false)}: closes the light engine and the chunk map and saves nothing,
     * then drops the fake players mods made for the level.
     *
     * @param save ignored: the level is temporary
     */
    public static void close(ServerChunkCache chunks, boolean save) throws IOException {
        try {
            chunks.getLightEngine().close();
            chunks.chunkMap.close();
        } finally {
            FakePlayerFactory.unloadLevel((ServerLevel) chunks.getLevel());
        }
    }
}
