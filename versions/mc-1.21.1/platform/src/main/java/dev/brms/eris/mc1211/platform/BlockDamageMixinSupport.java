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

    private static volatile Handler handler;

    private BlockDamageMixinSupport() {}

    public static Handler handler() {
        return handler;
    }

    public static void handler(Handler value) {
        handler = value;
    }

    /** Clears the handler only if it is still {@code expected} (a closing bridge's own). */
    public static void clear(Handler expected) {
        if (handler == expected) {
            handler = null;
        }
    }
}
