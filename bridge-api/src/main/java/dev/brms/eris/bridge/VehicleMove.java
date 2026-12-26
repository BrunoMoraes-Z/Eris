// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A vehicle moved or turned in this tick (ADR-062). Bukkit: {@code VehicleMoveEvent}, which cannot
 * be cancelled. Fired after the vehicle's tick, only when the position or rotation differs, so a
 * vehicle at rest costs one comparison and no payload.
 *
 * <p>A handler may move the vehicle or its riders. The platform reads the position again after the
 * handlers, so such a move is not reported as the next one.
 *
 * @param vehicle the vehicle
 * @param from where it was: for a minecart at the start of the tick, for any other vehicle at the
 *     last report, which includes what its rider's client did between two ticks
 * @param to where it is
 */
public record VehicleMove(EntityBridge vehicle, LocationRecord from, LocationRecord to) {

    public VehicleMove {
        Objects.requireNonNull(vehicle, "vehicle");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
    }
}
