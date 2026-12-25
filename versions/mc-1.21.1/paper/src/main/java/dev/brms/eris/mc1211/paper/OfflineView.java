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
 * threads; off the main thread the view therefore never touches the game. Names and the list
 * lookups come from the shared {@link PlayerCache} (the last value the main thread saw); the
 * answers a plugin acts on (played before, ban, whitelist, profile) are read on the next tick with
 * a brief wait, and the cache answers when no tick does (ADR-009 Amendment D).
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

    /**
     * Off the main thread a recorded time is answered at once. {@code 0} may only mean that nothing
     * was read yet, so the game is asked for it, as for {@link #isBanned}.
     */
    long firstPlayed() {
        PlayerCache.Known known = cached();
        if (!server.isPrimaryThread() && known.first != 0) {
            return known.first;
        }
        return server.readBrieflyOnMainThread(
                "first played read",
                () -> known.first = live().firstPlayed(),
                () -> known.first);
    }

    /** As {@link #firstPlayed}. */
    long lastPlayed() {
        PlayerCache.Known known = cached();
        if (!server.isPrimaryThread() && known.last != 0) {
            return known.last;
        }
        return server.readBrieflyOnMainThread(
                "last played read",
                () -> known.last = live().lastPlayed(),
                () -> known.last);
    }

    /**
     * For a wrapped player the answer was recorded on entry and holds for the whole session, so
     * other threads get it at once. So does a recorded {@code true} of anyone else: only {@code
     * false} may be out of date.
     */
    boolean hasPlayedBefore() {
        PlayerCache.Known known = cached();
        if (!server.isPrimaryThread()
                && (known.played || server.objects().onlinePlayer(uuid) != null)) {
            return known.played;
        }
        return server.readBrieflyOnMainThread(
                "played-before read",
                () -> known.played = live().hasPlayedBefore(),
                () -> known.played);
    }

    /**
     * Off the main thread it asks the game on the next tick, because a cached answer would outlive
     * an expiry or a pardon. It waits only briefly; the cache answers when the tick does not.
     */
    boolean isBanned() {
        PlayerCache.Known known = cached();
        return server.readBrieflyOnMainThread(
                "ban list read", () -> known.banned = live().isBanned(), () -> known.banned);
    }

    boolean isWhitelisted() {
        PlayerCache.Known known = cached();
        return server.readBrieflyOnMainThread(
                "whitelist read",
                () -> known.whitelisted = live().isWhitelisted(),
                () -> known.whitelisted);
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

    /**
     * The profile: the connected player's own, else the server's cached one, else name and UUID
     * only. A plugin may write the result back, so an empty answer for a connected player would
     * erase the skin: when no tick answers, the profile recorded while connected is used.
     */
    PlayerProfile profile() {
        String name = name();
        PlayerCache.Known known = cached();
        Optional<ProfileData> data =
                server.readBrieflyOnMainThread(
                        "player profile read",
                        () ->
                                server.objects()
                                        .rememberProfile(uuid)
                                        .or(() -> server.bridge().profiles().cached(uuid)),
                        () -> Optional.ofNullable(known.profile));
        ErisPlayerProfile profile =
                data.isPresent()
                        ? server.objects().profile(data.get())
                        : server.objects().profile(uuid, name);
        // Anything but the profile of the connected player may lack properties it really has: the
        // player is logging in, or no tick answered.
        if (data.isEmpty() || data.get() != known.profile) {
            profile.propertiesUnread();
        }
        return profile;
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
