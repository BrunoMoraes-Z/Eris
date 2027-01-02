// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A world border as one client shall see it (ADR-072). It holds nobody back: the server still uses
 * the border of the world.
 *
 * @param centerX the centre
 * @param centerZ the centre
 * @param size the width now
 * @param targetSize the width it moves to; the same as {@code size} when it does not move
 * @param millis how long it moves
 * @param warningBlocks from which distance the screen turns red
 * @param warningSeconds how long before a moving border arrives the screen turns red
 */
public record BorderView(
        double centerX,
        double centerZ,
        double size,
        double targetSize,
        long millis,
        int warningBlocks,
        int warningSeconds) {}
