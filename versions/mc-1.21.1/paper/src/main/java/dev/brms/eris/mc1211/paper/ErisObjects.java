// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.PlayerBridge;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;

/**
 * The only place that creates Bukkit objects (roadmap guard-rail G2). Every other class asks here,
 * so there is exactly one wrapper per live player (identity and {@code ==} comparisons in plugins
 * hold) and the CraftBukkit facade (ADR-012, option B) can later swap the concrete classes created
 * here without touching a call site.
 */
final class ErisObjects {

    private final ErisServer server;
    private final GameBridge bridge;
    private final ErisConsoleSender console;
    private final ConcurrentHashMap<UUID, ErisPlayer> players = new ConcurrentHashMap<>();

    ErisObjects(ErisServer server, GameBridge bridge) {
        this.server = server;
        this.bridge = bridge;
        this.console = new ErisConsoleSender(server, bridge.console());
    }

    /** The Bukkit wrapper of a bridge player, created on first use and unique per player. */
    ErisPlayer player(PlayerBridge player) {
        return players.computeIfAbsent(player.uuid(), id -> new ErisPlayer(server, player));
    }

    /** The server console. */
    ConsoleCommandSender console() {
        return console;
    }

    /**
     * Wraps any command source: players as {@code Player}, the console as the console and every
     * other source (command block, RCON, a test harness) as a console-like sender of its own, so a
     * reply goes back to whoever ran the command and not to the server log.
     */
    CommandSender sender(CommandSenderBridge sender) {
        if (sender instanceof PlayerBridge playerBridge) {
            return player(playerBridge);
        }
        return sender == bridge.console() ? console : new ErisConsoleSender(server, sender);
    }

    /** Drops the wrapper of a player who left. */
    void forget(UUID uuid) {
        players.remove(uuid);
    }
}
