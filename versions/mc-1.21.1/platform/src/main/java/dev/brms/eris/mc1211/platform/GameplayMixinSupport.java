// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/**
 * Entry of the gameplay Mixins into the bridge (M4). The handler is null unless a plugin listens to
 * a Mixin-backed event, so a server without such plugins pays one volatile read and the Mixin
 * returns. A handler never throws: on a failure it logs one line and answers "not handled" (fail
 * open).
 */
public final class GameplayMixinSupport {

    /** What the Mixins call; implemented by the bridge's gameplay hooks. */
    public interface Handler {
        /**
         * A player sent the new text of a sign. Returns null when nothing changed, an empty list
         * when a plugin cancelled the edit, otherwise the four lines to store as JSON text
         * components.
         */
        List<String> sign(ServerPlayer player, BlockPos pos, boolean front, List<String> lines);
    }

    private static volatile Handler handler;

    private GameplayMixinSupport() {}

    public static Handler handler() {
        return handler;
    }

    public static void handler(Handler value) {
        handler = value;
    }
}
