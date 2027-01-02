// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

/**
 * A kick made while a plugin handler runs removes the player after the action that raised the event
 * (ADR-009 amendment). The removal saves the player: done inside the handler, the game code that
 * raised the event would go on with a player already saved, and items could end up both in the
 * saved data and in the world.
 *
 * <p>Only the removal waits. The kick event, its cancel and the disconnect packet happen at once.
 * On a network connection the game normally removes the player later anyway, because the close
 * lands on another thread; this makes that certain.
 */
public final class KickDelivery {

    private static final String FIRE_CLASS = SimpleHookPoint.class.getName();
    private static final String TICK_CLASS = ErisServerHooks.class.getName();

    private static final System.Logger LOGGER = System.getLogger("eris");

    // The removals left for later that may still be pending; server thread only. Pruned at each
    // addition and emptied when plugins stop.
    private static final List<ServerGamePacketListenerImpl> WAITING = new ArrayList<>();
    // Set once plugins are being stopped: no tick need come, so nothing waits any more.
    private static boolean stopping;

    private KickDelivery() {}

    /** A server is about to start. */
    public static void starting() {
        stopping = false;
        WAITING.clear();
    }

    /**
     * Plugins are about to be stopped (ADR-009 amendment I). A handler that stopped the server may
     * have left removals that no tick will finish: they are made now, so that the quit events still
     * reach the plugins. From here on a kick removes the player inline.
     */
    public static void stopping(MinecraftServer server) {
        stopping = true;
        List<ServerGamePacketListenerImpl> waiting = List.copyOf(WAITING);
        WAITING.clear();
        for (ServerGamePacketListenerImpl game : waiting) {
            if (!listed(server, game)) {
                continue;
            }
            try {
                // The connection may not have closed yet; only a closed one is removed.
                if (game.getConnection().isConnected()) {
                    game.getConnection()
                            .disconnect(
                                    Component.translatable(
                                            "multiplayer.disconnect.server_shutdown"));
                }
                finish(game);
            } catch (RuntimeException failed) {
                // The stop still saves and removes whoever is left.
                LOGGER.log(System.Logger.Level.ERROR, "Eris could not finish a kick", failed);
            }
        }
    }

    private static boolean listed(MinecraftServer server, ServerGamePacketListenerImpl game) {
        return server.getPlayerList().getPlayers().contains(game.player);
    }

    /**
     * Called where {@code disconnect} would remove the player inline. Returns whether the removal
     * is left for later; it is then already arranged.
     */
    public static boolean later(ServerCommonPacketListenerImpl listener) {
        if (!PlatformHooks.KICK.active()
                || !(listener instanceof ServerGamePacketListenerImpl game)) {
            return false;
        }
        MinecraftServer server = game.player.server;
        // Not isRunning: a handler that stops the server clears it in the middle of a tick,
        // with the action still to finish. isStopped is set once the tick loop has ended.
        if (!server.isSameThread() || stopping || server.isStopped() || !inHandler()) {
            return false;
        }
        WAITING.removeIf(other -> !listed(server, other));
        WAITING.add(game);
        Connection connection = game.getConnection();
        // The game's connection tick removes a closed connection it knows. One it does not tick
        // (a player a mod created) is finished by a task of the server queue.
        if (!server.getConnection().getConnections().contains(connection)) {
            server.tell(new TickTask(server.getTickCount(), () -> finish(game)));
        }
        return true;
    }

    private static void finish(ServerGamePacketListenerImpl game) {
        // Already removed by something else: a second call would only log a warning.
        if (!game.player.hasDisconnected()) {
            game.getConnection().handleDisconnection();
        }
    }

    /**
     * Whether a plugin handler is on the stack. Every handler runs under {@link
     * SimpleHookPoint#fire}, so no hook has to say so itself. The tick events do not count: they
     * fire between actions, with nothing to finish. (The plugin scheduler is not a hook: it runs
     * from its own tick listener, {@code ServerTicks}.)
     */
    private static boolean inHandler() {
        return StackWalker.getInstance()
                .walk(frames -> {
                    Iterator<StackWalker.StackFrame> it = frames.iterator();
                    while (it.hasNext()) {
                        StackWalker.StackFrame frame = it.next();
                        if (frame.getMethodName().equals("fire")
                                && frame.getClassName().equals(FIRE_CLASS)) {
                            return it.hasNext() && !isTick(it.next());
                        }
                    }
                    return false;
                });
    }

    private static boolean isTick(StackWalker.StackFrame caller) {
        return caller.getClassName().equals(TICK_CLASS)
                && (caller.getMethodName().equals("onTickStart")
                        || caller.getMethodName().equals("onTickEnd"));
    }
}
