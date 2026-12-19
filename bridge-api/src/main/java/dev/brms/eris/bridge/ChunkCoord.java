// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Chunk coordinates (block coordinate divided by 16, rounded down).
 *
 * @param x chunk x
 * @param z chunk z
 */
public record ChunkCoord(int x, int z) {}
