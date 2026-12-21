// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;

/**
 * The join and quit lines held back while plugins run (ADR-034 B). The Mixins store the game's own
 * line instead of broadcasting it; the {@code PlayerLoggedInEvent} and {@code PlayerLoggedOutEvent}
 * listeners of Eris take it, let the plugins change it and broadcast the result. A {@code RETURN}
 * inject flushes whatever is still held, so a line is never lost and an entry never outlives the
 * method that stored it.
 *
 * <p>Only touched while {@link PlatformHooks#JOIN} or {@link PlatformHooks#QUIT} is active, so a
 * server without plugins never loads this class. Main thread, keyed by the player's UUID.
 */
public final class ErisJoinState {

    private static final Map<UUID, Component> JOIN = new ConcurrentHashMap<>();
    private static final Map<UUID, Component> QUIT = new ConcurrentHashMap<>();

    private ErisJoinState() {}

    /** Holds the join line the game was about to broadcast. */
    public static void holdJoin(ServerPlayer player, Component message) {
        JOIN.put(player.getUUID(), message);
    }

    /** Holds the quit line the game was about to broadcast (the kick leave message included). */
    public static void holdQuit(ServerPlayer player, Component message) {
        QUIT.put(player.getUUID(), message);
    }

    /** Removes and returns the held join line, or {@code null} when none is held. */
    public static Component takeJoin(ServerPlayer player) {
        return JOIN.remove(player.getUUID());
    }

    /** Removes and returns the held quit line, or {@code null} when none is held. */
    public static Component takeQuit(ServerPlayer player) {
        return QUIT.remove(player.getUUID());
    }

    /** Drops both entries of a player (the player is gone). */
    public static void forget(ServerPlayer player) {
        JOIN.remove(player.getUUID());
        QUIT.remove(player.getUUID());
    }

    /** Whether any line is held; for tests: it must be empty after join, quit and kick. */
    public static boolean anyHeld() {
        return !JOIN.isEmpty() || !QUIT.isEmpty();
    }

    /** Broadcasts a held join line to everybody, joiner included, as the game would have. */
    public static void flushJoin(PlayerList list, ServerPlayer player) {
        Component held = takeJoin(player);
        if (held != null) {
            list.broadcastSystemMessage(held, false);
        }
    }

    /** Broadcasts a held quit line to the players that stay. */
    public static void flushQuit(PlayerList list, ServerPlayer player) {
        Component held = takeQuit(player);
        if (held != null) {
            broadcastExcept(list, held, player);
        }
    }

    /** The line to the console and every player but {@code leaver}; blank text sends nothing. */
    public static void broadcastExcept(PlayerList list, Component message, ServerPlayer leaver) {
        if (message.getString().isEmpty()) {
            return;
        }
        list.broadcastSystemMessage(message, p -> p == leaver ? null : message, false);
    }
}
