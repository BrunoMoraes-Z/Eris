// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * An axis-aligned box in world space, in blocks (ADR-066).
 *
 * @param min the corner with the lowest coordinates
 * @param max the corner with the highest coordinates
 */
public record Box3d(Vec3d min, Vec3d max) {

    public Box3d {
        Objects.requireNonNull(min, "min");
        Objects.requireNonNull(max, "max");
        if (min.x() > max.x() || min.y() > max.y() || min.z() > max.z()) {
            throw new IllegalArgumentException("min above max: " + min + ", " + max);
        }
    }
}
