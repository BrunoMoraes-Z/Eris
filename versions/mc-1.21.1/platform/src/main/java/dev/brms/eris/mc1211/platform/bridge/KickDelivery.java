// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import java.util.Iterator;
import net.minecraft.network.Connection;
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

    private KickDelivery() {}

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
        if (!server.isSameThread() || !server.isRunning() || !inHandler()) {
            return false;
        }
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
     * SimpleHookPoint#fire}, so no hook has to say so itself. The tick hooks do not count: the
     * plugin scheduler runs under them, with no game action to finish.
     */
    private static boolean inHandler() {
        return StackWalker.getInstance()
                .walk(
                        frames -> {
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
