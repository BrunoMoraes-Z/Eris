// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Entry of the target block Mixin into the bridge ({@code TargetHitEvent}, ADR-071). The switch is
 * null unless a plugin listens. Server thread only.
 */
public final class TargetBlockSupport {

    /** The signal a hit gives, or none at all when refused. */
    public record Verdict(boolean cancelled, int strength) {}

    public interface Handler {
        Verdict hit(Level level, BlockHitResult ray, Entity projectile, int strength);
    }

    private static volatile Handler handler;
    // Whether the hit in progress was refused; read by the two sites that follow the question.
    private static boolean refused;

    private TargetBlockSupport() {}

    public static Handler handler() {
        return handler;
    }

    public static void set(Handler next) {
        handler = next;
    }

    public static void clear(Object current) {
        if (handler == current) {
            handler = null;
        }
    }

    public static boolean refused() {
        return refused;
    }

    public static void refused(boolean value) {
        refused = value;
    }
}
