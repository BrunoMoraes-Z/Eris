// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Paper 1.21.1's threshold for {@code PlayerMoveEvent} (ADR-030, verified in {@code
 * ServerGamePacketListenerImpl#handleMovePlayer}). One definition shared by the platform and the
 * benchmarks. Pure and allocation-free, so the platform can run it before building any payload.
 */
public final class MoveThreshold {

    /** Squared distance (1/256) the position must exceed. */
    public static final double DISTANCE_SQUARED = 0.00390625;

    /** Sum of the absolute yaw and pitch change, in degrees (no wrapping), it must exceed. */
    public static final float ROTATION_DEGREES = 10.0f;

    private MoveThreshold() {}

    /** Whether the move from the last reported position to the new one fires the event. */
    public static boolean exceeds(
            double lastX,
            double lastY,
            double lastZ,
            float lastYaw,
            float lastPitch,
            double x,
            double y,
            double z,
            float yaw,
            float pitch) {
        double dx = lastX - x;
        double dy = lastY - y;
        double dz = lastZ - z;
        return dx * dx + dy * dy + dz * dz > DISTANCE_SQUARED
                || Math.abs(lastYaw - yaw) + Math.abs(lastPitch - pitch) > ROTATION_DEGREES;
    }
}
