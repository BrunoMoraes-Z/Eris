// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A position in a world: the world's dimension key plus coordinates and rotation. The value type
 * behind {@code org.bukkit.Location}; it carries the key, never a world object, so it stays valid
 * while a world is unloaded and reloaded (ARCHITECTURE section 9.2, ADR-015).
 *
 * <p>{@code yaw} and {@code pitch} are Minecraft's degrees, not normalised; the binding converts to
 * and from Bukkit's convention when they differ. Coordinates are finite (see {@link Vec3d}).
 *
 * @param worldKey the dimension key, for example {@code minecraft:overworld} or {@code
 *     twilightforest:twilight_forest} (never the Bukkit world name)
 * @param x east-west coordinate
 * @param y vertical coordinate
 * @param z north-south coordinate
 * @param yaw horizontal rotation in degrees
 * @param pitch vertical rotation in degrees
 */
public record LocationRecord(
        String worldKey, double x, double y, double z, float yaw, float pitch) {

    public LocationRecord {
        if (worldKey == null || worldKey.isEmpty()) {
            throw new IllegalArgumentException("worldKey must not be empty");
        }
        Vec3d.requireFinite("x", x);
        Vec3d.requireFinite("y", y);
        Vec3d.requireFinite("z", z);
        if (!Float.isFinite(yaw)) {
            throw new IllegalArgumentException("yaw not finite: " + yaw);
        }
        if (!Float.isFinite(pitch)) {
            throw new IllegalArgumentException("pitch not finite: " + pitch);
        }
    }

    /** The coordinates as a point. */
    public Vec3d position() {
        return new Vec3d(x, y, z);
    }

    /** The same place with another rotation. */
    public LocationRecord withRotation(float newYaw, float newPitch) {
        return new LocationRecord(worldKey, x, y, z, newYaw, newPitch);
    }

    /** The chunk that contains this position (floor division by 16). */
    public ChunkCoord chunk() {
        return new ChunkCoord(
                Math.floorDiv((int) Math.floor(x), 16), Math.floorDiv((int) Math.floor(z), 16));
    }
}
