// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** A vehicle hit a block (ADR-070). */
public record VehicleHitBlock(EntityBridge vehicle, BlockRef block, Vec3d velocity) {}
