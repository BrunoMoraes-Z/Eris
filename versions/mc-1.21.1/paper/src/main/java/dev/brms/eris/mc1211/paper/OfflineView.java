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
 * threads; off the main thread the view therefore answers from the last snapshot it took on the
 * main thread and never touches the game.
 */
final class OfflineView {

    /** What the directory said the last time it was asked on the main thread. */
    private record Snapshot(
            String name,
            long first,
            long last,
            boolean played,
            boolean banned,
            boolean whitelisted) {}

    private static final Snapshot UNKNOWN = new Snapshot(null, 0, 0, false, false, false);

    private final ErisServer server;
    private final UUID uuid;
    private volatile Snapshot snapshot;

    OfflineView(ErisServer server, UUID uuid, String nameHint) {
        this.server = server;
        this.uuid = uuid;
        this.snapshot =
                nameHint == null ? UNKNOWN : new Snapshot(nameHint, 0, 0, false, false, false);
    }

    UUID uuid() {
        return uuid;
    }

    private Snapshot read() {
        if (!server.isPrimaryThread()) {
            return snapshot;
        }
        OfflinePlayerBridge player = server.bridge().offlinePlayers().byUuid(uuid);
        Snapshot fresh =
                new Snapshot(
                        player.name().orElse(snapshot.name),
                        player.firstPlayed(),
                        player.lastPlayed(),
                        player.hasPlayedBefore(),
                        player.isBanned(),
                        player.isWhitelisted());
        snapshot = fresh;
        return fresh;
    }

    String name() {
        return read().name;
    }

    long firstPlayed() {
        return read().first;
    }

    long lastPlayed() {
        return read().last;
    }

    boolean hasPlayedBefore() {
        return read().played;
    }

    boolean isBanned() {
        return read().banned;
    }

    boolean isWhitelisted() {
        return read().whitelisted;
    }

    void setWhitelisted(boolean whitelisted) {
        requireMain("setWhitelisted");
        server.bridge().offlinePlayers().byUuid(uuid).setWhitelisted(whitelisted);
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
