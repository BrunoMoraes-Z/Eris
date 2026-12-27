// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A block a ray meets (ADR-066).
 *
 * @param block the block
 * @param side the face the ray enters
 * @param position the point where it enters
 */
public record BlockHit(BlockCoord block, BlockSide side, Vec3d position) {

    public BlockHit {
        Objects.requireNonNull(block, "block");
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(position, "position");
    }
}
