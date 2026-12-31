// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.brms.eris.bridge.ServerPing;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PingMixinSupport;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The server list hook (ADR-069 track 4), with real sockets against the test server. Each test
 * finishes inside its own method, so the one handler of the Mixins is never shared between two.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held for its scope
public final class ServerPingGameTests {

    private static final int TIMEOUT_MILLIS = 10_000;
    private static final long PING_TOKEN = 0x1234_5678_9abcL;

    private static int port;

    private ServerPingGameTests() {}

    @GameTest(template = "empty", batch = "serverping", timeoutTicks = 200)
    public static void serverPingUneditedAnswerIsTheGames(GameTestHelper helper) {
        ErisPingHooks hooks = hooks();
        try {
            require(MixinAudit.isApplied("ServerStatusPacketListenerImplMixin"), "listener mixin");
            require(PingMixinSupport.handler() == null, "a handler before any subscriber");
            byte[] games = status(helper);
            require(MixinAudit.isApplied("ServerHandshakePacketListenerImplMixin"), "handshake");
            List<ServerPing> seen = new CopyOnWriteArrayList<>();
            try (Subscription subscription =
                    hooks.ping()
                            .subscribe(ping -> {
                                seen.add(ping);
                                // Writing an equal value is no edit.
                                ping.max(ping.max());
                                ping.motdJson(ping.motdJson());
                                ping.sample(ping.sample());
                            })) {
                byte[] asked = status(helper);
                require(java.util.Arrays.equals(games, asked), "bytes differ");
            }
            require(PingMixinSupport.handler() == null, "a handler after the last subscriber");
            require(seen.size() == 1, "fired " + seen.size() + " times");
            ServerPing ping = seen.get(0);
            require(ping.hostname().equals("eris.test"), "host " + ping.hostname());
            require(ping.port() == 4321, "port " + ping.port());
            require(ping.clientProtocol() == 767, "protocol " + ping.clientProtocol());
            require(ping.address() != null, "address");
            require(ping.max() == helper.getLevel().getServer().getMaxPlayers(), "max");
        } finally {
            hooks.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "serverping", timeoutTicks = 200)
    public static void serverPingEditKeepsTheRest(GameTestHelper helper) {
        ErisPingHooks hooks = hooks();
        try {
            JsonObject games = json(status(helper));
            Consumer<ServerPing> edit =
                    ping -> {
                        ping.motdJson("{\"text\":\"edited\"}");
                        ping.max(ping.max() + 7);
                        ping.versionName("Eris test");
                        ping.sample(List.of(new ServerPing.Listed(new UUID(1, 2), "Listed")));
                    };
            JsonObject edited;
            try (Subscription subscription = hooks.ping().subscribe(edit)) {
                edited = json(status(helper));
            }
            require(edited.get("isModded").getAsBoolean(), "isModded lost: " + edited);
            require(
                    edited.getAsJsonObject("description")
                            .get("text")
                            .getAsString()
                            .equals("edited"),
                    "motd");
            JsonObject players = edited.getAsJsonObject("players");
            require(
                    players.get("max").getAsInt()
                            == games.getAsJsonObject("players").get("max").getAsInt() + 7,
                    "max");
            require(players.getAsJsonArray("sample").size() == 1, "sample");
            require(
                    edited.getAsJsonObject("version").get("name").getAsString().equals("Eris test"),
                    "version name");
            require(
                    edited.getAsJsonObject("version")
                            .get("protocol")
                            .equals(games.getAsJsonObject("version").get("protocol")),
                    "protocol");
            require(edited.keySet().containsAll(games.keySet()), "members lost: " + edited);
            try (Subscription subscription =
                    hooks.ping().subscribe(ping -> ping.motdJson("{not a component"))) {
                JsonObject invalid = json(status(helper));
                require(
                        java.util.Objects.equals(
                                invalid.get("description"), games.get("description")),
                        "an invalid MOTD replaced the game's");
            }
        } finally {
            hooks.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "serverping")
    public static void serverPingPatchKeepsUnknownFields(GameTestHelper helper) {
        JsonObject tree =
                JsonParser.parseString(
                                "{\"description\":\"a\",\"modData\":{\"x\":null},"
                                        + "\"players\":{\"max\":5,\"online\":2,\"extra\":1},"
                                        + "\"version\":{\"name\":\"v\",\"protocol\":767,\"n\":2},"
                                        + "\"isModded\":true}")
                        .getAsJsonObject();
        ServerPing ping = ping(tree);
        ping.online(1);
        ping.protocol(3);
        require(ErisPingHooks.patch(tree, ping), "nothing changed");
        require(tree.has("modData") && tree.getAsJsonObject("modData").has("x"), "modData");
        require(tree.get("isModded").getAsBoolean(), "isModded");
        require(tree.getAsJsonObject("players").get("extra").getAsInt() == 1, "players.extra");
        require(tree.getAsJsonObject("players").get("online").getAsInt() == 1, "online");
        require(tree.getAsJsonObject("version").get("n").getAsInt() == 2, "version.n");

        ping = ping(tree);
        ping.hidePlayers(true);
        ping.online(40);
        ping.iconPng(new byte[] {1, 2, 3});
        require(ErisPingHooks.patch(tree, ping), "hide");
        require(!tree.has("players"), "players still sent: " + tree);
        require(tree.get("favicon").getAsString().equals("data:image/png;base64,AQID"), "icon");

        // Nothing to show before: both counts and the sample are written; no version: whole.
        JsonObject bare = JsonParser.parseString("{\"description\":\"a\"}").getAsJsonObject();
        ping = ping(bare);
        ping.online(9);
        require(!ErisPingHooks.patch(bare, ping), "a count of hidden players was written");
        ping.hidePlayers(false);
        ping.versionName("w");
        require(ErisPingHooks.patch(bare, ping), "show");
        require(bare.getAsJsonObject("players").get("online").getAsInt() == 9, "online");
        require(bare.getAsJsonObject("players").get("max").getAsInt() == 0, "max");
        require(bare.getAsJsonObject("version").has("protocol"), "protocol of a new version");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "serverping", timeoutTicks = 200)
    public static void serverPingCancelClosesUnanswered(GameTestHelper helper) {
        ErisPingHooks hooks = hooks();
        try (Subscription subscription = hooks.ping().subscribe(ping -> ping.cancelled(true))) {
            try (Client client = connect(helper)) {
                client.status(false);
                client.requireClosed("a cancelled ping was answered");
            }
        } finally {
            hooks.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "serverping", timeoutTicks = 200)
    public static void serverPingPongWaitsForTheStatus(GameTestHelper helper) {
        ErisPingHooks hooks = hooks();
        try (Subscription subscription =
                hooks.ping()
                        .subscribe(ping -> {
                            sleep(250);
                            ping.max(123);
                        })) {
            try (Client client = connect(helper)) {
                // Handshake, status request and ping request in one write.
                client.status(true);
                JsonObject status = json(client.read(0));
                require(status.getAsJsonObject("players").get("max").getAsInt() == 123, "edit");
                client.requirePong();
                client.requireClosed("open after the pong");
            }
        } finally {
            hooks.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "serverping", timeoutTicks = 400)
    public static void serverPingOverflowClosesUnanswered(GameTestHelper helper) {
        ErisPingHooks hooks = hooks();
        Blocked blocked = new Blocked(hooks);
        List<Client> clients = new ArrayList<>();
        try {
            blocked.fill(helper, clients, ErisPingHooks.QUEUE);
            try (Client over = connect(helper)) {
                over.status(false);
                over.requireClosed("a request over the queue was answered");
            }
            blocked.release.countDown();
            for (Client client : clients) {
                require(client.read(0).length > 0, "a queued request was not answered");
            }
        } finally {
            blocked.release.countDown();
            clients.forEach(Client::close);
            hooks.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "serverping", timeoutTicks = 400)
    public static void serverPingCloseLeavesNobodyAnswered(GameTestHelper helper) {
        ErisPingHooks hooks = hooks();
        Blocked blocked = new Blocked(hooks);
        List<Client> clients = new ArrayList<>();
        try {
            blocked.fill(helper, clients, 3);
            hooks.close();
            for (Client client : clients) {
                client.requireClosed("answered although the bridge closed");
            }
            require(PingMixinSupport.handler() == null, "a handler after the close");
        } finally {
            blocked.release.countDown();
            clients.forEach(Client::close);
            hooks.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "serverping", timeoutTicks = 400)
    public static void serverPingUnsubscribedQueueGetsTheGamesAnswer(GameTestHelper helper) {
        ErisPingHooks hooks = hooks();
        Blocked blocked = new Blocked(hooks);
        List<Client> clients = new ArrayList<>();
        try {
            blocked.fill(helper, clients, 1);
            blocked.subscription.close();
            blocked.release.countDown();
            Client queued = clients.get(clients.size() - 1);
            JsonObject answer = json(queued.read(0));
            require(
                    answer.getAsJsonObject("players").get("max").getAsInt() != Blocked.MAX,
                    "the queued request was edited");
        } finally {
            blocked.release.countDown();
            clients.forEach(Client::close);
            hooks.close();
        }
        helper.succeed();
    }

    /** Both threads held in a handler, and a number of requests queued behind them. */
    private static final class Blocked {
        static final int MAX = 4242;
        final CountDownLatch release = new CountDownLatch(1);
        private final CountDownLatch running = new CountDownLatch(ErisPingHooks.THREADS);
        private final ErisPingHooks hooks;
        final Subscription subscription;

        Blocked(ErisPingHooks hooks) {
            this.hooks = hooks;
            this.subscription =
                    hooks.ping()
                            .subscribe(ping -> {
                                running.countDown();
                                try {
                                    release.await(30, TimeUnit.SECONDS);
                                } catch (InterruptedException closing) {
                                    Thread.currentThread().interrupt();
                                }
                                ping.max(MAX);
                            });
        }

        void fill(GameTestHelper helper, List<Client> clients, int queued) {
            for (int i = 0; i < ErisPingHooks.THREADS; i++) {
                clients.add(connect(helper));
                clients.get(i).status(false);
            }
            await(() -> running.getCount() == 0, "the handlers did not start");
            for (int i = 0; i < queued; i++) {
                Client client = connect(helper);
                clients.add(client);
                client.status(false);
            }
            await(() -> hooks.queued() == queued, "queued " + hooks.queued() + " of " + queued);
        }
    }

    // ------------------------------------------------------------------ client

    private static final class Client implements AutoCloseable {
        private final Socket socket;
        private final DataInputStream in;

        Client(int port) {
            try {
                socket = new Socket(InetAddress.getLoopbackAddress(), port);
                socket.setSoTimeout(TIMEOUT_MILLIS);
                in = new DataInputStream(socket.getInputStream());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        /** Handshake and status request, and the ping request in the same write when asked. */
        void status(boolean ping) {
            try {
                ByteArrayOutputStream all = new ByteArrayOutputStream();
                ByteArrayOutputStream handshake = new ByteArrayOutputStream();
                varInt(handshake, 0);
                varInt(handshake, 767);
                byte[] host = "eris.test".getBytes(StandardCharsets.UTF_8);
                varInt(handshake, host.length);
                handshake.write(host);
                new DataOutputStream(handshake).writeShort(4321);
                varInt(handshake, 1);
                frame(all, handshake.toByteArray());
                frame(all, new byte[] {0});
                if (ping) {
                    ByteArrayOutputStream request = new ByteArrayOutputStream();
                    request.write(1);
                    new DataOutputStream(request).writeLong(PING_TOKEN);
                    frame(all, request.toByteArray());
                }
                socket.getOutputStream().write(all.toByteArray());
                socket.getOutputStream().flush();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        /** The body of the next packet, without its id, which must be {@code id}. */
        byte[] read(int id) {
            try {
                byte[] packet = new byte[readVarInt(in)];
                in.readFully(packet);
                require(packet[0] == id, "packet " + packet[0]);
                return java.util.Arrays.copyOfRange(packet, 1, packet.length);
            } catch (IOException e) {
                throw new GameTestAssertException("no answer: " + e);
            }
        }

        void requirePong() {
            byte[] body = read(1);
            require(java.nio.ByteBuffer.wrap(body).getLong() == PING_TOKEN, "pong");
        }

        void requireClosed(String message) {
            try {
                require(in.read() == -1, message);
            } catch (java.net.SocketTimeoutException open) {
                throw new GameTestAssertException(message + " (still open)");
            } catch (IOException reset) {
                // Closed by a reset.
            }
        }

        @Override
        public void close() {
            try {
                socket.close();
            } catch (IOException ignored) {
                // Nothing to do.
            }
        }
    }

    private static void frame(ByteArrayOutputStream out, byte[] packet) throws IOException {
        varInt(out, packet.length);
        out.write(packet);
    }

    private static void varInt(ByteArrayOutputStream out, int value) {
        while ((value & ~0x7F) != 0) {
            out.write(value & 0x7F | 0x80);
            value >>>= 7;
        }
        out.write(value);
    }

    private static int readVarInt(DataInputStream in) throws IOException {
        int value = 0;
        for (int shift = 0; ; shift += 7) {
            int next = in.readUnsignedByte();
            value |= (next & 0x7F) << shift;
            if ((next & 0x80) == 0) {
                return value;
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private static ErisPingHooks hooks() {
        return new ErisPingHooks(System.getLogger("eris-test"));
    }

    private static Client connect(GameTestHelper helper) {
        return new Client(listen(helper.getLevel().getServer()));
    }

    /** The test server listens on no port; one loopback listener is added for these tests. */
    private static int listen(MinecraftServer server) {
        if (port == 0) {
            try {
                int free;
                try (ServerSocket probe =
                        new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
                    free = probe.getLocalPort();
                }
                server.getConnection()
                        .startTcpServerListener(InetAddress.getLoopbackAddress(), free);
                port = free;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return port;
    }

    /** The status packet's body after one handshake, status request and ping. */
    private static byte[] status(GameTestHelper helper) {
        try (Client client = connect(helper)) {
            client.status(true);
            byte[] body = client.read(0);
            client.requirePong();
            return body;
        }
    }

    /** The JSON of a status packet body: a length and UTF-8 text. */
    private static JsonObject json(byte[] body) {
        try {
            DataInputStream in = new DataInputStream(new java.io.ByteArrayInputStream(body));
            byte[] text = new byte[readVarInt(in)];
            in.readFully(text);
            return JsonParser.parseString(new String(text, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static ServerPing ping(JsonObject tree) {
        return new ServerPing(null, "", 0, 767, ErisPingHooks.start(tree));
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void await(java.util.function.BooleanSupplier condition, String message) {
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT_MILLIS);
        while (!condition.getAsBoolean()) {
            require(System.nanoTime() < end, message);
            sleep(5);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new GameTestAssertException(message);
        }
    }
}
