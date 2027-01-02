// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Objects;

/**
 * A way a mob found (ADR-072, Paper's {@code Pathfinder.PathResult}). A copy: the mob may have
 * moved on since.
 *
 * @param points the centres of the blocks it passes, first to last
 * @param next the index of the point it walks to now; the size of the list when it has arrived
 * @param reaches whether the last point is the wanted one and not only the nearest to it
 */
public record MobPath(List<Vec3d> points, int next, boolean reaches) {
    public MobPath {
        points = List.copyOf(points);
        if (next < 0 || next > points.size()) {
            throw new IllegalArgumentException("next: " + next);
        }
    }
}
