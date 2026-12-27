// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

/**
 * Where a boat or a mod's vehicle was last reported to the move hook (ADR-062 section 4), kept in
 * primitives on the entity by {@code VehiclePlaceMixin}. A minecart needs none, the game keeps its
 * place at the start of the tick.
 */
public interface VehiclePlace {

    /** The subscription the place was recorded for, or 0 when none ever was. */
    int eris$generation();

    double eris$x();

    double eris$y();

    double eris$z();

    float eris$yaw();

    float eris$pitch();

    void eris$record(int generation, double x, double y, double z, float yaw, float pitch);
}
