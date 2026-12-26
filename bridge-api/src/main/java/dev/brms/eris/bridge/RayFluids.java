// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** Which fluids stop a ray (ADR-066), in the order of Bukkit's {@code FluidCollisionMode}. */
public enum RayFluids {
    NEVER,
    SOURCE_ONLY,
    ALWAYS
}
