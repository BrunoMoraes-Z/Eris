// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.KickCause;
import dev.brms.eris.bridge.LoginResult;
import dev.brms.eris.bridge.PlayerKick;
import dev.brms.eris.bridge.PlayerLogin;
import dev.brms.eris.bridge.PlayerPreLogin;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.mc1211.platform.bridge.ErisGameBridge;
import dev.brms.eris.mc1211.platform.bridge.LoginFlow;
import io.netty.channel.embedded.EmbeddedChannel;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.login.ClientboundGameProfilePacket;
import net.minecraft.network.protocol.login.ClientboundLoginDisconnectPacket;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the login, pre-login and kick hooks (Mixins on {@code
 * ServerLoginPacketListenerImpl}, {@code ServerConfigurationPacketListenerImpl} and {@code
 * ServerCommonPacketListenerImpl}). The login phase is driven for real: a listener over an embedded
 * channel receives the hello packet, and what the server sends back is read from the channel. The
 * hooks are observed through the bridge, so what is proven is the platform side; the Paper events
 * on top are covered by the binding tests and the Paper differential.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LoginGameTests {

    private LoginGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static ErisGameBridge bridge() {
        return PluginService.bridge();
    }

    @SuppressWarnings("unchecked")
    private static SimpleHookPoint<PlayerPreLogin> preLoginHook() {
        return (SimpleHookPoint<PlayerPreLogin>) bridge().hooks().preLogin();
    }

    @SuppressWarnings("unchecked")
    private static SimpleHookPoint<PlayerLogin> loginHook() {
        return (SimpleHookPoint<PlayerLogin>) bridge().hooks().login();
    }

    @SuppressWarnings("unchecked")
    private static SimpleHookPoint<PlayerKick> kickHook() {
        return (SimpleHookPoint<PlayerKick>) bridge().hooks().kick();
    }

    /** Every Mixin of the login and kick hooks was applied by Mixin. */
    @GameTest(template = "empty")
    public static void loginMixinsApplied(GameTestHelper helper) throws ClassNotFoundException {
        // Mixin applies on class load; the configuration listener is not loaded before a client
        // reaches that phase.
        Class.forName("net.minecraft.server.network.ServerConfigurationPacketListenerImpl");
        for (String mixin :
                List.of(
                        "ServerLoginPacketListenerImplMixin",
                        "ServerConfigurationPacketListenerImplMixin",
                        "ServerCommonPacketListenerImplMixin",
                        "ServerGamePacketListenerImplMixin")) {
            require(
                    helper,
                    MixinAudit.isApplied(mixin),
                    mixin + " was not applied: " + MixinAudit.describe());
        }
        helper.succeed();
    }

    // --- pre-login --------------------------------------------------------------------------

    /** A login over an embedded channel; {@code poll} reads what the server sent. */
    private record Login(
            ServerLoginPacketListenerImpl listener, EmbeddedChannel channel, String name) {

        @SuppressWarnings("unchecked")
        static Login start(GameTestHelper helper, String name) {
            Connection connection = new Connection(PacketFlow.SERVERBOUND);
            EmbeddedChannel channel = new EmbeddedChannel(connection);
            ServerLoginPacketListenerImpl listener =
                    new ServerLoginPacketListenerImpl(server(helper), connection, false);
            listener.handleHello(
                    new ServerboundHelloPacket(
                            name, UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes())));
            return new Login(listener, channel, name);
        }

        /** Ticks the listener like the server does and returns the packets sent so far. */
        List<Object> poll() {
            listener.tick();
            List<Object> sent = new ArrayList<>();
            Object packet;
            while ((packet = channel.readOutbound()) != null) {
                sent.add(packet);
            }
            return sent;
        }
    }

    private static boolean offlineLogins(GameTestHelper helper) {
        return !server(helper).usesAuthentication();
    }

    /**
     * With a subscriber the pre-login hook runs on a platform thread (neither the server thread nor
     * a network thread), a slow handler does not make the hello packet wait, and a refusal
     * disconnects with the plugin's message instead of letting the login go on.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void preLoginRunsOffThreadWithoutBlockingAndCanRefuse(GameTestHelper helper) {
        if (!offlineLogins(helper)) {
            helper.fail("The test server must run offline for the login tests");
            return;
        }
        Thread serverThread = Thread.currentThread();
        AtomicReference<Thread> allowedThread = new AtomicReference<>();
        AtomicBoolean refusedFired = new AtomicBoolean();
        Subscription subscription =
                preLoginHook()
                        .subscribe(event -> {
                            if (event.name().equals("PreAllowed")) {
                                allowedThread.set(Thread.currentThread());
                                sleep(300);
                            } else if (event.name().equals("PreRefused")) {
                                refusedFired.set(true);
                                event.result(LoginResult.KICK_OTHER);
                                event.message("{\"text\":\"refused by the test\"}");
                            }
                        });
        long started = System.nanoTime();
        Login allowed = Login.start(helper, "PreAllowed");
        long helloMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        require(
                helper,
                helloMillis < 150,
                "handleHello waited for a 300 ms plugin handler: " + helloMillis + " ms");
        Login refused = Login.start(helper, "PreRefused");
        AtomicBoolean allowedSeen = new AtomicBoolean();
        AtomicBoolean refusedSeen = new AtomicBoolean();
        helper.succeedWhen(() -> {
            for (Object packet : allowed.poll()) {
                if (packet instanceof ClientboundGameProfilePacket) {
                    allowedSeen.set(true);
                }
            }
            for (Object packet : refused.poll()) {
                if (packet instanceof ClientboundLoginDisconnectPacket disconnect
                        && disconnect.getReason().getString().equals("refused by the test")) {
                    refusedSeen.set(true);
                }
                require(
                        helper,
                        !(packet instanceof ClientboundGameProfilePacket),
                        "a refused login went on");
            }
            helper.assertTrue(allowedSeen.get(), "the allowed login never continued");
            helper.assertTrue(refusedSeen.get(), "the refusal was never sent");
            Thread thread = allowedThread.get();
            require(helper, thread != serverThread, "pre-login ran on the server thread");
            require(
                    helper,
                    thread.getName().startsWith("Eris pre-login"),
                    "unexpected thread " + thread.getName());
            subscription.close();
        });
    }

    /**
     * No plugin wants the hook (the switch is off, as on a server without plugins): the original
     * method runs inline, so the login continues in the very first tick and no handler is called.
     */
    @GameTest(template = "empty")
    public static void withoutPluginsPreLoginIsInlineAndUntouched(GameTestHelper helper) {
        if (!offlineLogins(helper)) {
            helper.fail("The test server must run offline for the login tests");
            return;
        }
        AtomicBoolean called = new AtomicBoolean();
        Subscription subscription = preLoginHook().subscribe(event -> called.set(true));
        PlatformHooks.LOGIN.setActive(false);
        try {
            Login login = Login.start(helper, "NoPlugins");
            // The game answers in the very first tick: it accepts the profile, or its own checks
            // (the test server may be full) refuse it. Either way nothing waited for a thread.
            boolean answered =
                    login.poll().stream()
                            .anyMatch(packet ->
                                    packet instanceof ClientboundGameProfilePacket
                                            || packet instanceof ClientboundLoginDisconnectPacket);
            require(helper, answered, "the login did not continue inline");
            require(helper, !called.get(), "the hook ran although it was off");
        } finally {
            PlatformHooks.LOGIN.setActive(true);
            subscription.close();
        }
        helper.succeed();
    }

    // --- login ------------------------------------------------------------------------------

    /**
     * The login hook sees the game's verdict, a subscriber may turn it into "allowed" (a VIP on a
     * full server) or leave it, and the player it sees is a real {@code ServerPlayer} that the game
     * would place.
     */
    @GameTest(template = "empty")
    public static void loginHookCarriesTheGamesVerdictAndMayOverrideIt(GameTestHelper helper) {
        GameProfile vip = new GameProfile(UUID.randomUUID(), "LoginVip");
        GameProfile regular = new GameProfile(UUID.randomUUID(), "LoginRegular");
        Component full = Component.translatable("multiplayer.disconnect.server_full");
        AtomicReference<LoginResult> seen = new AtomicReference<>();
        Subscription subscription =
                loginHook()
                        .subscribe(event -> {
                            seen.set(event.gameResult());
                            if (event.player().name().equals("LoginVip")) {
                                event.result(LoginResult.ALLOWED);
                            }
                        });
        try {
            var list = server(helper).getPlayerList();
            var address = new InetSocketAddress("127.0.0.1", 1);
            ClientInformation information = ClientInformation.createDefault();

            LoginFlow.LoginDecision allowed =
                    LoginFlow.login(list, address, vip, information, full);
            require(helper, allowed != null, "no decision although the hook has a subscriber");
            require(helper, seen.get() == LoginResult.KICK_FULL, "verdict seen: " + seen.get());
            require(helper, allowed.refusal() == null, "the VIP override was not honoured");
            require(
                    helper,
                    allowed.player().getGameProfile().getName().equals("LoginVip"),
                    "the decision does not carry the created player");

            LoginFlow.LoginDecision refused =
                    LoginFlow.login(list, address, regular, information, full);
            require(helper, refused.refusal() == full, "the game's own component was not kept");

            LoginFlow.LoginDecision accepted =
                    LoginFlow.login(list, address, regular, information, null);
            require(helper, accepted.refusal() == null, "an accepted login was refused");
            require(helper, seen.get() == LoginResult.ALLOWED, "verdict seen: " + seen.get());
            LoginFlow.placementFailed(allowed.player());
            LoginFlow.placementFailed(accepted.player());
        } finally {
            subscription.close();
        }
        helper.succeed();
    }

    /**
     * The LuckPerms flow end to end through the platform: data loaded by a plugin at pre-login (off
     * the server thread), a permissible injected at login, and the permission bridge, which is what
     * mods ask, answering from it before the player is even placed.
     */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void luckPermsStyleFlowIsSeenByModPermissionChecks(GameTestHelper helper)
            throws Exception {
        GameProfile profile =
                new GameProfile(
                        UUID.nameUUIDFromBytes("OfflinePlayer:LpGame".getBytes()), "LpGame");
        PlayerPreLogin pre =
                new PlayerPreLogin(
                        "LpGame",
                        profile.getId(),
                        null,
                        false,
                        "",
                        new dev.brms.eris.bridge.ProfileData(profile.getId(), "LpGame", List.of()));
        CompletableFuture.runAsync(() -> preLoginHook().fire(pre)).get(10, TimeUnit.SECONDS);
        LoginFlow.LoginDecision decision =
                LoginFlow.login(
                        server(helper).getPlayerList(),
                        new InetSocketAddress("127.0.0.1", 1),
                        profile,
                        ClientInformation.createDefault(),
                        null);
        require(helper, decision != null && decision.refusal() == null, "login was refused");
        try {
            Tri granted = bridge().permissions().check(profile.getId(), "lp.fromdb");
            require(
                    helper,
                    granted == Tri.TRUE,
                    "the injected permissible is not seen: " + granted);
            Tri other = bridge().permissions().check(profile.getId(), "lp.other");
            require(helper, other != Tri.TRUE, "unrelated node granted: " + other);
        } finally {
            LoginFlow.placementFailed(decision.player());
        }
        helper.succeed();
    }

    // --- kick -------------------------------------------------------------------------------

    @SuppressWarnings("removal") // the only mock server player the game offers
    private static ServerPlayer mockPlayer(GameTestHelper helper) {
        return helper.makeMockServerPlayerInLevel();
    }

    @SuppressWarnings("removal")
    private static List<Object> sent(ServerPlayer player) {
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.getConnection().channel();
        List<Object> packets = new ArrayList<>();
        Object packet;
        while ((packet = channel.readOutbound()) != null) {
            packets.add(packet);
        }
        return packets;
    }

    /** A cancelled kick leaves the connection alone and sends nothing. */
    @GameTest(template = "empty")
    public static void aCancelledKickDoesNotDisconnect(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        AtomicReference<KickCause> cause = new AtomicReference<>();
        Subscription subscription =
                kickHook()
                        .subscribe(event -> {
                            cause.set(event.cause());
                            event.cancelled(true);
                        });
        try {
            sent(player);
            player.connection.disconnect(Component.translatable("multiplayer.disconnect.kicked"));
            require(helper, cause.get() == KickCause.KICK_COMMAND, "cause: " + cause.get());
            require(
                    helper,
                    sent(player).stream().noneMatch(p -> p instanceof ClientboundDisconnectPacket),
                    "a cancelled kick sent a disconnect");
            require(
                    helper,
                    player.connection.getConnection().isConnected(),
                    "a cancelled kick closed the connection");
        } finally {
            subscription.close();
            server(helper).getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /** The reason is editable, the cause comes from the game's message, once per connection. */
    @GameTest(template = "empty")
    public static void kickReasonIsEditableAndFiresOncePerConnection(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        List<KickCause> causes = new ArrayList<>();
        Subscription subscription =
                kickHook()
                        .subscribe(event -> {
                            causes.add(event.cause());
                            event.reason("{\"text\":\"edited reason\"}");
                        });
        try {
            sent(player);
            player.connection.disconnect(Component.translatable("multiplayer.disconnect.idling"));
            // Vanilla may disconnect again (a timeout after a kick): no second event.
            player.connection.disconnect(Component.translatable("disconnect.timeout"));
            require(helper, causes.equals(List.of(KickCause.IDLING)), "causes: " + causes);
            boolean edited =
                    sent(player).stream()
                            .anyMatch(p ->
                                    p instanceof ClientboundDisconnectPacket d
                                            && d.reason().getString().equals("edited reason"));
            require(helper, edited, "the edited reason was not sent");
        } finally {
            subscription.close();
        }
        helper.succeed();
    }

    /** A kick through the bridge (Player#kick of a plugin) reports PLUGIN, never a guess. */
    @GameTest(template = "empty")
    public static void aPluginKickReportsPlugin(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        AtomicReference<KickCause> cause = new AtomicReference<>();
        Subscription subscription = kickHook().subscribe(event -> cause.set(event.cause()));
        try {
            bridge().player(player.getUUID()).orElseThrow().kick("bye");
            require(helper, cause.get() == KickCause.PLUGIN, "cause: " + cause.get());
        } finally {
            subscription.close();
        }
        helper.succeed();
    }

    /** The leave message a handler chose replaces the "left the game" broadcast. */
    @GameTest(template = "empty")
    public static void kickLeaveMessageReplacesTheBroadcast(GameTestHelper helper) {
        ServerPlayer leaving = mockPlayer(helper);
        ServerPlayer watching = mockPlayer(helper);
        Subscription subscription =
                kickHook()
                        .subscribe(event -> {
                            if (event.player().uuid().equals(leaving.getUUID())) {
                                event.leaveMessage("{\"text\":\"custom goodbye\"}");
                            }
                        });
        try {
            sent(watching);
            leaving.connection.disconnect(Component.translatable("multiplayer.disconnect.kicked"));
            leaving.connection.onDisconnect(
                    new DisconnectionDetails(Component.literal("kicked in the test")));
            boolean said =
                    sent(watching).stream()
                            .anyMatch(p ->
                                    p instanceof ClientboundSystemChatPacket chat
                                            && chat.content().getString().equals("custom goodbye"));
            require(helper, said, "the custom leave message was not broadcast");
        } finally {
            subscription.close();
            server(helper).getPlayerList().remove(watching);
        }
        helper.succeed();
    }

    /** With the switch off, as on a server without plugins, no kick handler is called. */
    @GameTest(template = "empty")
    public static void withoutPluginsAKickIsUntouched(GameTestHelper helper) {
        ServerPlayer player = mockPlayer(helper);
        AtomicBoolean called = new AtomicBoolean();
        Subscription subscription = kickHook().subscribe(event -> called.set(true));
        PlatformHooks.KICK.setActive(false);
        try {
            sent(player);
            player.connection.disconnect(Component.translatable("multiplayer.disconnect.kicked"));
            require(helper, !called.get(), "the hook ran although it was off");
            require(
                    helper,
                    sent(player).stream().anyMatch(p -> p instanceof ClientboundDisconnectPacket),
                    "the kick did not go through");
        } finally {
            PlatformHooks.KICK.setActive(true);
            subscription.close();
        }
        helper.succeed();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
