// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.brigadier.tree.RootCommandNode;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.server.level.ServerPlayer;

/**
 * Entry of the command list Mixin into the bridge (ADR-069 track 2). One volatile handler, null
 * unless a plugin listens.
 */
public final class CommandListSupport {

    /** What the Mixin calls; implemented by the bridge. None of them throws. */
    public interface Handler {
        /**
         * Whether the send that is starting is to be put off: the handler has then queued it, or it
         * was asked for from inside the event of the same player.
         */
        boolean defers(ServerPlayer player);

        /** The tree of {@code player} is built; hidden root labels are taken out of it. */
        void edit(ServerPlayer player, RootCommandNode<SharedSuggestionProvider> root);
    }

    private static volatile Handler handler;

    private CommandListSupport() {}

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
