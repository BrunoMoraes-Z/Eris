// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.profile.PlayerProfile;
import dev.brms.eris.bridge.OfflinePlayerBridge;
import dev.brms.eris.bridge.ProfileData;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.entity.Player;

/**
 * What {@code OfflinePlayer} answers, shared by {@link ErisOfflinePlayer} and {@link ErisPlayer}
 * (an online {@code Player} is an {@code OfflinePlayer} too). The directory is a main-thread
 * contract, but plugins (Vault economies, PlaceholderAPI) ask for names and flags from worker
 * threads; off the main thread the view therefore answers from the shared {@link PlayerCache} (the
 * last value the main thread saw) and never touches the game.
 */
final class OfflineView {

    private final ErisServer server;
    private final UUID uuid;

    OfflineView(ErisServer server, UUID uuid, String nameHint) {
        this.server = server;
        this.uuid = uuid;
        server.playerCache().name(uuid, nameHint);
    }

    UUID uuid() {
        return uuid;
    }

    ErisServer server() {
        return server;
    }

    private OfflinePlayerBridge live() {
        return server.bridge().offlinePlayers().byUuid(uuid);
    }

    private PlayerCache.Known cached() {
        return server.playerCache().of(uuid);
    }

    String name() {
        if (server.isPrimaryThread()) {
            server.playerCache().name(uuid, live().name().orElse(null));
        }
        return cached().name;
    }

    long firstPlayed() {
        PlayerCache.Known known = cached();
        if (server.isPrimaryThread()) {
            known.first = live().firstPlayed();
        }
        return known.first;
    }

    long lastPlayed() {
        PlayerCache.Known known = cached();
        if (server.isPrimaryThread()) {
            known.last = live().lastPlayed();
        }
        return known.last;
    }

    boolean hasPlayedBefore() {
        PlayerCache.Known known = cached();
        if (server.isPrimaryThread()) {
            known.played = live().hasPlayedBefore();
        }
        return known.played;
    }

    /**
     * Off the main thread it waits for the tick, as the ban list does: a cached answer would
     * outlive an expiry or a pardon. While the server stops no tick follows and the cache answers.
     */
    boolean isBanned() {
        PlayerCache.Known known = cached();
        if (!server.isPrimaryThread() && server.isStopping()) {
            return known.banned;
        }
        return server.readOnMainThread("ban list read", () -> known.banned = live().isBanned());
    }

    boolean isWhitelisted() {
        PlayerCache.Known known = cached();
        if (server.isPrimaryThread()) {
            known.whitelisted = live().isWhitelisted();
        }
        return known.whitelisted;
    }

    void setWhitelisted(boolean whitelisted) {
        requireMain("setWhitelisted");
        live().setWhitelisted(whitelisted);
        cached().whitelisted = whitelisted;
    }

    boolean isOp() {
        return server.permissions().isOp(uuid);
    }

    void setOp(boolean op) {
        server.permissions().setOp(uuid, op);
    }

    Player onlinePlayer() {
        return server.isPrimaryThread()
                ? server.getPlayer(uuid)
                : server.objects().onlinePlayer(uuid);
    }

    /** The profile: the connected player's own, else the cache, else name and UUID only. */
    PlayerProfile profile() {
        String name = name();
        if (server.isPrimaryThread()) {
            Optional<ProfileData> data =
                    server.bridge()
                            .profiles()
                            .ofPlayer(uuid)
                            .or(() -> server.bridge().profiles().cached(uuid));
            if (data.isPresent()) {
                return server.objects().profile(data.get());
            }
        }
        return server.objects().profile(uuid, name);
    }

    Map<String, Object> serialize() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("UUID", uuid.toString());
        return result;
    }

    private void requireMain(String what) {
        if (!server.isPrimaryThread()) {
            throw new IllegalStateException(what + " must be called on the main thread");
        }
    }
}
