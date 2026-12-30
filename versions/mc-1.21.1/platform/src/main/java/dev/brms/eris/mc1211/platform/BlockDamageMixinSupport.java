// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;

/**
 * Entry of the start of mining into the bridge (ADR-067, {@code BlockDamageEvent}). The handler is
 * one volatile field, null unless a plugin listens.
 */
public final class BlockDamageMixinSupport {

    /** Server thread; never throws. */
    public interface Handler {
        /**
         * @param progress the game's destroy progress of one tick; 1 or more breaks at once
         * @return the progress to go on with, or {@link Float#NaN} when the start is refused
         */
        float damaged(ServerPlayer player, BlockPos pos, Direction face, float progress);
    }

    /** A player stopped mining (ADR-071 track A1). Server thread; never throws. */
    public interface Aborts {
        void aborted(ServerPlayer player, BlockPos pos);
    }

    private static volatile Handler handler;
    private static volatile Aborts aborts;

    private BlockDamageMixinSupport() {}

    public static Handler handler() {
        return handler;
    }

    public static void handler(Handler value) {
        handler = value;
    }

    public static Aborts aborts() {
        return aborts;
    }

    public static void aborts(Aborts value) {
        aborts = value;
    }

    /** As {@link #clear}. */
    public static void clearAborts(Aborts expected) {
        if (aborts == expected) {
            aborts = null;
        }
    }

    /** Clears the handler only if it is still {@code expected} (a closing bridge's own). */
    public static void clear(Handler expected) {
        if (handler == expected) {
            handler = null;
        }
    }
}
