// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * How much a world holds now (ADR-072).
 *
 * @param entities entities in loaded chunks
 * @param blockEntities block entities in chunks that tick
 * @param tickingBlockEntities block entities the world ticks
 * @param chunks chunks that tick
 */
public record WorldCounts(int entities, int blockEntities, int tickingBlockEntities, int chunks) {
    public static final WorldCounts NONE = new WorldCounts(0, 0, 0, 0);
}
