// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A block position with its world, version-neutral (ADR-027). Used for the dispenser that fired a
 * projectile ({@link EntityBridge#shooterBlock()}).
 *
 * @param worldKey the dimension key of the world, for example {@code minecraft:overworld}
 * @param pos the block position
 */
public record BlockRef(String worldKey, BlockCoord pos) {}
