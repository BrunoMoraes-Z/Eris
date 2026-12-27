// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Entry of the lectern Mixins into the bridge (ADR-062). The hook switch is one volatile handler
 * field, null unless a plugin listens. A handler never throws.
 */
public final class LecternMixinSupport {

    /** A real player about to take the book from a lectern. */
    public interface Take {
        /**
         * @return true when a plugin refused it
         */
        boolean takeRefused(ServerPlayer player, LecternBlockEntity lectern);
    }

    private static volatile Take take;

    private LecternMixinSupport() {}

    public static Take take() {
        return take;
    }

    public static void set(Take handler) {
        take = handler;
    }

    /** Switches off what {@code handler} still holds; a newer handler's switch stays. */
    public static void clear(Object handler) {
        if (take == handler) {
            take = null;
        }
    }

    /**
     * Whether the game may take the book: the handler allowed it, and the lectern it was asked
     * about is still there with a book, so that a handler that broke or emptied it cannot get the
     * book handed out a second time.
     */
    public static boolean mayTake(Take handler, Player player, LecternBlockEntity lectern) {
        if (!(player instanceof ServerPlayer server)
                || player instanceof FakePlayer
                || !(lectern.getLevel() instanceof ServerLevel level)
                || !server.getServer().isSameThread()) {
            return true;
        }
        return !handler.takeRefused(server, lectern)
                && !lectern.isRemoved()
                && level.getBlockEntity(lectern.getBlockPos()) == lectern
                && lectern.hasBook();
    }
}
