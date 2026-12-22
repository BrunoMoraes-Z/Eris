// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.BlockPos;

/**
 * Entry of the {@code ServerPlayerGameMode#destroyBlock} return hook into the bridge (ADR-031
 * Amendment B). NeoForge fires {@code BlockDropsEvent} only when the break produced drops, but
 * Bukkit's {@code BlockDropItemEvent} also fires, with an empty list, for a creative break and for
 * a break with the wrong tool. The hook calls {@link Handler#afterBreak} once the game finished the
 * break, and the handler fires the empty event when the drops path did not. The handler is null
 * until a plugin runtime opens, so a server without plugins pays one volatile read per player
 * break.
 */
public final class BlockDropMixinSupport {

    /** What the hook calls; implemented by the bridge's block hooks. */
    public interface Handler {
        /**
         * A player's {@code destroyBlock(pos)} returned {@code broken}. Runs on the server thread
         * after the block is gone. Never throws.
         */
        void afterBreak(BlockPos pos, boolean broken);
    }

    private static volatile Handler handler;

    private BlockDropMixinSupport() {}

    /** The current handler, or null when no plugin runtime is open. */
    public static Handler handler() {
        return handler;
    }

    /** Installs or clears the handler. */
    public static void handler(Handler value) {
        handler = value;
    }

    /** Clears the handler only if it is still {@code expected} (a closing bridge's own). */
    public static synchronized void clear(Handler expected) {
        if (handler == expected) {
            handler = null;
        }
    }
}
