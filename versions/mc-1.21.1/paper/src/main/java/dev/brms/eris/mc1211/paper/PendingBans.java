// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ProfileBan;
import dev.brms.eris.bridge.ProfileData;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.entity.Player;

/**
 * The bans of unknown names that wait for Mojang's answer (ADR-052 section 3), by lower-case name.
 * Server thread only; the lookup itself runs elsewhere and its answer comes back through the main
 * queue. Every outcome is logged, because the plugin got {@code null} and will not learn more.
 */
final class PendingBans {

    /** As {@code PlayerList.BAN_DATE_FORMAT}. */
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("yyyy-MM-dd 'at' HH:mm:ss z", Locale.ROOT);

    /** The latest {@code addBan} of a name; a later one replaces the values, not the lookup. */
    private static final class Request {
        String name;
        String reason;
        String source;
        Instant created;
        Instant end;

        /** UUIDs pardoned since: the answer may name one of them. */
        final Set<UUID> pardoned = new HashSet<>();
    }

    private final ErisServer server;
    private final Map<String, Request> open = new LinkedHashMap<>();
    private final Set<String> warnedPardons = new HashSet<>();
    private boolean closed;

    PendingBans(ErisServer server) {
        this.server = server;
    }

    void ban(String name, String reason, String source, Instant end) {
        Logger logger = server.getLogger();
        if (closed) {
            logger.warning("[Eris] '" + name + "' was NOT banned: the server is stopping");
            return;
        }
        String key = key(name);
        Request request = open.get(key);
        boolean started = request == null;
        if (started) {
            request = new Request();
            open.put(key, request);
        }
        request.name = name;
        request.reason = reason;
        request.source = source;
        // Milliseconds, as the dates of the game's entries, which finish() compares with.
        request.created = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        request.pardoned.clear();
        request.end = end;
        logger.info("[Eris] The ban of '" + name + "' waits for the profile lookup");
        if (started) {
            lookUp(key, request);
        }
    }

    /** Drops the open request of a name, if there is one. */
    boolean cancel(String name) {
        Request request = open.remove(key(name));
        if (request != null) {
            server.getLogger()
                    .info("[Eris] The waiting ban of '" + request.name + "' was cancelled");
        }
        return request != null;
    }

    /** Keeps a waiting ban from undoing a pardon by UUID. */
    void pardoned(UUID uuid) {
        open.values().forEach(request -> request.pardoned.add(uuid));
    }

    /** One warning per name for a pardon that found no ban. */
    void nothingToPardon(String name) {
        if (warnedPardons.add(key(name))) {
            server.getLogger()
                    .warning(
                            "[Eris] Nothing was pardoned for '"
                                    + name
                                    + "': no player is known to hold the name and no ban is stored"
                                    + " under it");
        }
    }

    /** Called once, after the last drain of the main queue. */
    void close() {
        closed = true;
        if (!open.isEmpty()) {
            server.getLogger()
                    .warning(
                            "[Eris] The server stops before these waiting bans were applied; they"
                                    + " are NOT banned: "
                                    + String.join(
                                            ", ",
                                            open.values().stream().map(r -> r.name).toList()));
            open.clear();
        }
    }

    private void lookUp(String key, Request request) {
        CompletableFuture<Optional<ProfileData>> lookup;
        try {
            lookup = server.bridge().profiles().lookup(request.name);
        } catch (RuntimeException failure) {
            lookup = CompletableFuture.failedFuture(failure);
        }
        lookup.whenComplete((found, failure) ->
                server.mainQueue().execute(() -> finish(key, request, found, failure)));
    }

    private void finish(
            String key, Request request, Optional<ProfileData> found, Throwable failure) {
        // Pardoned or superseded while the lookup ran.
        if (!open.remove(key, request)) {
            return;
        }
        Logger logger = server.getLogger();
        String notBanned = "[Eris] '" + request.name + "' was NOT banned: ";
        if (failure != null) {
            Throwable cause =
                    failure instanceof CompletionException && failure.getCause() != null
                            ? failure.getCause()
                            : failure;
            logger.warning(notBanned + "the profile lookup gave no answer (" + cause + ")");
            return;
        }
        if (found == null || found.isEmpty()) {
            logger.warning(notBanned + "no account has this name");
            return;
        }
        UUID uuid = found.get().uuid();
        String name = found.get().name();
        String who = "'" + name + "' (" + uuid + ")";
        if (request.pardoned.contains(uuid)) {
            logger.info("[Eris] " + who + " was pardoned while the lookup ran; not banned");
            return;
        }
        try {
            for (ProfileBan ban : server.bridge().serverInfo().profileBans()) {
                // A ban written while we waited, such as by /ban, is the newer decision.
                if (ban.uuid().equals(uuid) && !ban.entry().created().isBefore(request.created)) {
                    logger.info(
                            "[Eris] " + who + " was banned while the lookup ran; that ban stays");
                    return;
                }
            }
            new ErisProfileBanList(server)
                    .ban(uuid, name, request.reason, request.source, request.created, request.end);
        } catch (RuntimeException broken) {
            logger.log(Level.WARNING, notBanned + "the ban could not be written", broken);
            return;
        }
        logger.info("[Eris] Banned " + who + " after the profile lookup");
        kickIfOnline(uuid, request);
    }

    /** The player joined during the wait; on Paper the login would have been refused. */
    @SuppressWarnings("deprecation") // kickPlayer takes the legacy text the game would show
    private void kickIfOnline(UUID uuid, Request request) {
        Player player = server.objects().onlinePlayer(uuid);
        if (player == null || request.end != null && !request.end.isAfter(Instant.now())) {
            return;
        }
        String reason =
                request.reason == null || request.reason.isBlank()
                        ? Bans.DEFAULT_REASON
                        : request.reason;
        // The text of the game's login refusal (multiplayer.disconnect.banned.*).
        String text = "You are banned from this server.\nReason: " + reason;
        if (request.end != null) {
            text +=
                    "\nYour ban will be removed on "
                            + DATE.format(request.end.atZone(ZoneId.systemDefault()));
        }
        player.kickPlayer(text);
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
