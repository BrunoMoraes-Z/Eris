// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.ProfileData;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.OfflinePlayer;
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
    private final CraftFacade facade;
    private final ConcurrentHashMap<UUID, ErisPlayer> players = new ConcurrentHashMap<>();

    ErisObjects(ErisServer server, GameBridge bridge, CraftFacade facade) {
        this.server = server;
        this.facade = facade;
        this.bridge = bridge;
        this.console = new ErisConsoleSender(server, bridge.console());
    }

    /** The Bukkit wrapper of a bridge player, created on first use and unique per player. */
    ErisPlayer player(PlayerBridge player) {
        return players.computeIfAbsent(
                player.uuid(),
                id -> {
                    server.playerCache().name(id, player.name());
                    return facade == null
                            ? new ErisPlayer(server, player)
                            : facade.newPlayer(server, player);
                });
    }

    /** The wrapped online players; safe on any thread (joins wrap, quits forget). */
    java.util.Collection<ErisPlayer> onlinePlayers() {
        return java.util.List.copyOf(players.values());
    }

    /** The wrapper of a player who is online and was already wrapped; safe on any thread. */
    ErisPlayer onlinePlayer(UUID uuid) {
        return players.get(uuid);
    }

    /**
     * A player that may be offline. The online {@code Player} when connected, as in Paper (the same
     * object, so identity comparisons hold), otherwise a new view over the UUID.
     */
    OfflinePlayer offlinePlayer(UUID uuid, String nameHint) {
        ErisPlayer online = players.get(uuid);
        if (online != null) {
            return online;
        }
        return new ErisOfflinePlayer(server, uuid, nameHint);
    }

    /** A new, mutable profile. */
    ErisPlayerProfile profile(UUID uuid, String name) {
        return new ErisPlayerProfile(server, uuid, name);
    }

    /** A new, mutable profile holding the data the game reported. */
    ErisPlayerProfile profile(ProfileData data) {
        return new ErisPlayerProfile(server, data);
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
        server.permissions().detach(uuid);
    }
}
