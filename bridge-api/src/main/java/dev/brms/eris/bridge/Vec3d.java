// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A point or a vector in world space, in blocks (or blocks per tick for velocity). Plain doubles so
 * the contract names no game type. Components are finite; the constructor rejects NaN and
 * infinities the way Bukkit's {@code Location#checkFinite} does.
 *
 * @param x east-west component
 * @param y vertical component
 * @param z north-south component
 */
public record Vec3d(double x, double y, double z) {

    /** The zero vector. */
    public static final Vec3d ZERO = new Vec3d(0, 0, 0);

    public Vec3d {
        requireFinite("x", x);
        requireFinite("y", y);
        requireFinite("z", z);
    }

    static void requireFinite(String name, double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " not finite: " + value);
        }
    }
}
