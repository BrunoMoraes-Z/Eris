// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.bridge.TimeSkip;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;

/**
 * Entry of the world event Mixins into the bridge (ADR-070 track W): save, time skip, spawn change
 * and {@code /gamerule}. One volatile handler, null unless a plugin listens to one of them.
 */
public final class WorldEventMixinSupport {

    /** What the Mixins call; implemented by the bridge's world hooks. None of them throws. */
    public interface Handler {
        /** A level is about to be saved. */
        void saving(ServerLevel level);

        /** The time is about to jump by {@code amount}; null when nobody was asked. */
        TimeSkip timeSkip(ServerLevel level, TimeSkip.Cause cause, long amount);

        /** The spawn of {@code level} changed. */
        void spawnChanged(ServerLevel level, BlockPos previous, float previousAngle);

        /**
         * {@code /gamerule} is about to write {@code value}. True when the command should write it
         * itself; false when a plugin refused it, or changed it and the handler wrote that.
         */
        boolean gameRuleCommand(CommandSourceStack source, GameRules.Key<?> key, String value);
    }

    private static volatile Handler handler;

    private WorldEventMixinSupport() {}

    public static Handler handler() {
        return handler;
    }

    public static void set(Handler next) {
        handler = next;
    }

    /** Switches off what {@code held} still holds; a newer handler stays. */
    public static void clear(Handler held) {
        if (handler == held) {
            handler = null;
        }
    }
}
