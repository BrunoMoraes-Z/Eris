// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import dev.brms.eris.bridge.ServerPing;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.PingMixinSupport;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.protocol.status.ClientboundStatusResponsePacket;
import net.minecraft.network.protocol.status.ServerStatus;

/**
 * The server list hook (ADR-069 section 4) and the pool it runs on (ADR-009 Amendment G): 2 daemon
 * threads, created on first use and left to time out, and a queue of 64. A request over that, or
 * still queued or running when the bridge closes, ends unanswered. A request queued when the last
 * subscriber left, or one the hook machinery fails on, gets the game's answer.
 *
 * <p>The answer is edited as JSON: only the edited members are written into what the game would
 * have sent, so {@code isModded} and fields of mods stay.
 */
final class ErisPingHooks implements PingMixinSupport.Handler {

    static final int THREADS = 2;
    static final int QUEUE = 64;

    private static final String ICON_PREFIX = "data:image/png;base64,";

    /** HTML escaping as the game's own; nulls kept, so a mod's null field survives an edit. */
    private static final Gson GSON = new GsonBuilder().serializeNulls().create();

    private final System.Logger logger;
    private final SimpleHookPoint<ServerPing> ping;
    private final ActivatingHookPoint<ServerPing> active;
    private final Object poolLock = new Object();
    private ThreadPoolExecutor pool;
    private volatile boolean closed;

    ErisPingHooks(System.Logger logger) {
        this.logger = logger;
        this.ping = new SimpleHookPoint<>("server.ping", logger);
        this.active = new ActivatingHookPoint<>(ping, this::sync);
    }

    ActivatingHookPoint<ServerPing> ping() {
        return active;
    }

    private synchronized void sync() {
        if (ping.hasSubscribers() && !closed) {
            PingMixinSupport.set(this);
        } else {
            PingMixinSupport.clear(this);
        }
    }

    void close() {
        closed = true;
        PingMixinSupport.clear(this);
        List<Runnable> waiting = List.of();
        synchronized (poolLock) {
            if (pool != null) {
                waiting = pool.shutdownNow();
            }
        }
        for (Runnable request : waiting) {
            ((Request) request).finish(null);
        }
    }

    @Override
    public void answer(
            Connection connection,
            ClientboundStatusResponsePacket response,
            String hostname,
            int port,
            int protocol,
            Consumer<ClientboundStatusResponsePacket> done) {
        JsonObject tree;
        ServerPing request;
        try {
            tree = tree(response);
            request =
                    new ServerPing(
                            connection.getRemoteAddress() instanceof InetSocketAddress address
                                    ? address
                                    : null,
                            hostname,
                            port,
                            protocol,
                            start(tree));
        } catch (RuntimeException e) {
            logger.log(System.Logger.Level.WARNING, "The server ping hook failed", e);
            done.accept(response);
            return;
        }
        ThreadPoolExecutor executor = executor();
        if (executor == null) {
            done.accept(null);
            return;
        }
        try {
            executor.execute(new Request(connection, response, tree, request, done));
        } catch (RejectedExecutionException full) {
            done.accept(null);
        }
    }

    /** Requests waiting for a thread. */
    int queued() {
        synchronized (poolLock) {
            return pool == null ? 0 : pool.getQueue().size();
        }
    }

    private ThreadPoolExecutor executor() {
        synchronized (poolLock) {
            if (pool == null && !closed) {
                AtomicInteger ids = new AtomicInteger();
                pool =
                        new ThreadPoolExecutor(
                                THREADS,
                                THREADS,
                                30,
                                TimeUnit.SECONDS,
                                new ArrayBlockingQueue<>(QUEUE),
                                task -> {
                                    Thread thread =
                                            new Thread(
                                                    task,
                                                    "Eris server ping #" + ids.incrementAndGet());
                                    thread.setDaemon(true);
                                    return thread;
                                });
                pool.allowCoreThreadTimeOut(true);
            }
            return closed ? null : pool;
        }
    }

    private final class Request implements Runnable {
        private final Connection connection;
        private final ClientboundStatusResponsePacket response;
        private final JsonObject tree;
        private final ServerPing request;
        private final Consumer<ClientboundStatusResponsePacket> done;

        Request(
                Connection connection,
                ClientboundStatusResponsePacket response,
                JsonObject tree,
                ServerPing request,
                Consumer<ClientboundStatusResponsePacket> done) {
            this.connection = connection;
            this.response = response;
            this.tree = tree;
            this.request = request;
            this.done = done;
        }

        @Override
        public void run() {
            if (!connection.isConnected()) {
                return;
            }
            if (!ping.hasSubscribers()) {
                finish(response);
                return;
            }
            ClientboundStatusResponsePacket answer = response;
            try {
                ping.fire(request);
                if (request.cancelled()) {
                    answer = null;
                } else if (request.edited() && patch(tree, request)) {
                    answer =
                            new ClientboundStatusResponsePacket(
                                    response.status(), GSON.toJson(tree));
                }
            } catch (RuntimeException e) {
                logger.log(System.Logger.Level.WARNING, "The server ping hook failed", e);
                answer = response;
            }
            // A handler cut short by the close must not let an unedited answer out.
            finish(closed ? null : answer);
        }

        void finish(ClientboundStatusResponsePacket answer) {
            try {
                connection.channel().eventLoop().execute(() -> done.accept(answer));
            } catch (RejectedExecutionException stopped) {
                // The network threads are gone, and the connection with them.
            }
        }
    }

    /** What the game would send, as a JSON tree of its own. */
    static JsonObject tree(ClientboundStatusResponsePacket response) {
        String cached = response.cachedStatus();
        JsonElement json =
                cached != null
                        ? JsonParser.parseString(cached)
                        : ServerStatus.CODEC
                                .encodeStart(JsonOps.INSTANCE, response.status())
                                .getOrThrow();
        return json.getAsJsonObject();
    }

    static ServerPing.Answer start(JsonObject tree) {
        JsonElement description = tree.get("description");
        JsonObject players = object(tree, "players");
        JsonObject version = object(tree, "version");
        List<ServerPing.Listed> sample = new ArrayList<>();
        if (players != null && players.get("sample") instanceof JsonArray entries) {
            for (JsonElement element : entries) {
                JsonObject entry = element.getAsJsonObject();
                sample.add(
                        new ServerPing.Listed(
                                UUID.fromString(entry.get("id").getAsString()),
                                entry.get("name").getAsString()));
            }
        }
        JsonElement favicon = tree.get("favicon");
        byte[] icon = null;
        if (favicon != null && favicon.getAsString().startsWith(ICON_PREFIX)) {
            icon =
                    Base64.getDecoder()
                            .decode(
                                    favicon.getAsString()
                                            .substring(ICON_PREFIX.length())
                                            .replace("\n", ""));
        }
        return new ServerPing.Answer(
                description == null ? "\"\"" : GSON.toJson(description),
                players == null ? 0 : players.get("online").getAsInt(),
                players == null ? 0 : players.get("max").getAsInt(),
                players == null,
                sample,
                version == null ? "" : version.get("name").getAsString(),
                version == null ? 0 : version.get("protocol").getAsInt(),
                icon);
    }

    /** Writes the edited members into {@code tree}; false when none of them changed it. */
    static boolean patch(JsonObject tree, ServerPing ping) {
        boolean changed = false;
        if (ping.edited(ServerPing.Member.MOTD)) {
            JsonElement motd = component(ping.motdJson());
            if (motd != null) {
                tree.add("description", motd);
                changed = true;
            }
        }
        changed |= patchPlayers(tree, ping);
        boolean name = ping.edited(ServerPing.Member.VERSION_NAME);
        boolean protocol = ping.edited(ServerPing.Member.PROTOCOL);
        if (name || protocol) {
            JsonObject version = object(tree, "version");
            if (version == null) {
                version = new JsonObject();
                tree.add("version", version);
                name = true;
                protocol = true;
            }
            if (name) {
                version.addProperty("name", ping.versionName());
            }
            if (protocol) {
                version.addProperty("protocol", ping.protocol());
            }
            changed = true;
        }
        if (ping.edited(ServerPing.Member.ICON)) {
            byte[] icon = ping.iconPng();
            if (icon == null) {
                tree.remove("favicon");
            } else {
                tree.addProperty(
                        "favicon", ICON_PREFIX + Base64.getEncoder().encodeToString(icon));
            }
            changed = true;
        }
        return changed;
    }

    private static boolean patchPlayers(JsonObject tree, ServerPing ping) {
        if (ping.hidePlayers()) {
            return tree.remove("players") != null;
        }
        JsonObject players = object(tree, "players");
        boolean shown = players == null;
        if (shown) {
            players = new JsonObject();
            tree.add("players", players);
        }
        boolean changed = shown;
        if (shown || ping.edited(ServerPing.Member.MAX)) {
            players.addProperty("max", ping.max());
            changed = true;
        }
        if (shown || ping.edited(ServerPing.Member.ONLINE)) {
            players.addProperty("online", ping.online());
            changed = true;
        }
        if (shown || ping.edited(ServerPing.Member.SAMPLE)) {
            if (ping.sample().isEmpty()) {
                // As the game's codec, which leaves an empty sample out.
                players.remove("sample");
            } else {
                JsonArray sample = new JsonArray();
                for (ServerPing.Listed listed : ping.sample()) {
                    JsonObject entry = new JsonObject();
                    entry.addProperty("id", listed.uuid().toString());
                    entry.addProperty("name", listed.name());
                    sample.add(entry);
                }
                players.add("sample", sample);
            }
            changed = true;
        }
        return changed;
    }

    /** The text as a component the client can read, or null. */
    private static JsonElement component(String json) {
        try {
            JsonElement parsed = JsonParser.parseString(json);
            return ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, parsed).result().isPresent()
                    ? parsed
                    : null;
        } catch (JsonParseException invalid) {
            return null;
        }
    }

    private static JsonObject object(JsonObject parent, String name) {
        return parent.get(name) instanceof JsonObject object ? object : null;
    }
}
