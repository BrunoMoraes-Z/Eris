// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.world.phys.Vec3;

/**
 * Paper's four movement settings of one minecart (ADR-057 section 8), which NeoForge does not have.
 * Only a plugin write creates the holder, it is never saved, and it is kept apart from NeoForge's
 * own speed cap, air speeds and air drag, which mods write and restore. A vector nobody set is
 * {@code null}, so the game's own computation is left alone.
 */
public final class MinecartSettings {

    /** Paper's default speed limit, and the divisor that turns a setting into a factor. */
    public static final double DEFAULT_MAX_SPEED = 0.4;

    private volatile double maxSpeed = DEFAULT_MAX_SPEED;
    private volatile boolean slowWhenEmpty = true;
    private volatile Vec3 flying;
    private volatile Vec3 derailed;

    public double maxSpeed() {
        return maxSpeed;
    }

    public void maxSpeed(double speed) {
        maxSpeed = speed;
    }

    /** What a limit of the game is multiplied by; exactly 1 until the speed is set. */
    public double speedFactor() {
        return maxSpeed / DEFAULT_MAX_SPEED;
    }

    public boolean slowWhenEmpty() {
        return slowWhenEmpty;
    }

    public void slowWhenEmpty(boolean slow) {
        slowWhenEmpty = slow;
    }

    /** The flying velocity factor, {@code null} until set. */
    public Vec3 flying() {
        return flying;
    }

    public void flying(Vec3 factor) {
        flying = factor;
    }

    /** The derailed velocity factor, {@code null} until set. */
    public Vec3 derailed() {
        return derailed;
    }

    public void derailed(Vec3 factor) {
        derailed = factor;
    }
}
