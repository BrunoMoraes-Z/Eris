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
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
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
import net.minecraft.server.players.PlayerList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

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
        // The login listener is only loaded by the first login of a test; do not depend on order.
        Class.forName("net.minecraft.server.network.ServerLoginPacketListenerImpl");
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
            ServerLoginPacketListenerImpl listener,
            EmbeddedChannel channel,
            String name,
            List<String> trace) {

        @SuppressWarnings("unchecked")
        static Login start(GameTestHelper helper, String name) {
            Connection connection = new Connection(PacketFlow.SERVERBOUND);
            EmbeddedChannel channel = new EmbeddedChannel(connection);
            ServerLoginPacketListenerImpl listener =
                    new ServerLoginPacketListenerImpl(server(helper), connection, false);
            listener.handleHello(
                    new ServerboundHelloPacket(
                            name, UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes())));
            return new Login(listener, channel, name, new ArrayList<>());
        }

        /** Ticks the listener like the server does and returns the packets sent so far. */
        List<Object> poll() {
            listener.tick();
            List<Object> sent = new ArrayList<>();
            Object packet;
            while ((packet = channel.readOutbound()) != null) {
                sent.add(packet);
                trace.add(
                        packet instanceof ClientboundLoginDisconnectPacket d
                                ? "disconnect:" + d.getReason().getString()
                                : packet.getClass().getSimpleName());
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
    // The allowed handler is held on a latch, not a wall-clock sleep. Each poll ticks the login
    // listener, the game drops a login after 600 ticks, and the test server ticks as fast as it
    // can:
    // the ticks after the release are therefore paced. The timeout is only a safety net.
    @GameTest(template = "empty", timeoutTicks = 20000)
    public static void preLoginRunsOffThreadWithoutBlockingAndCanRefuse(GameTestHelper helper) {
        if (!offlineLogins(helper)) {
            helper.fail("The test server must run offline for the login tests");
            return;
        }
        Thread serverThread = Thread.currentThread();
        AtomicReference<Thread> allowedThread = new AtomicReference<>();
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean handlerReturned = new AtomicBoolean();
        Subscription subscription =
                preLoginHook()
                        .subscribe(event -> {
                            if (event.name().equals("PreAllowed")) {
                                allowedThread.set(Thread.currentThread());
                                await(release);
                                handlerReturned.set(true);
                            } else if (event.name().equals("PreRefused")) {
                                event.result(LoginResult.KICK_OTHER);
                                event.messageJson("{\"text\":\"refused by the test\"}");
                            }
                        });
        Login allowed = Login.start(helper, "PreAllowed");
        require(helper, !handlerReturned.get(), "handleHello waited for the plugin handler");
        // The listener keeps ticking while the plugin decides, and the login does not go on.
        for (int tick = 0; tick < 20; tick++) {
            require(
                    helper,
                    allowed.poll().stream()
                            .noneMatch(ClientboundGameProfilePacket.class::isInstance),
                    "the login went on before the plugin decided");
        }
        release.countDown();
        Login refused = Login.start(helper, "PreRefused");
        AtomicBoolean allowedSeen = new AtomicBoolean();
        AtomicBoolean refusedSeen = new AtomicBoolean();
        AtomicBoolean refusedWentOn = new AtomicBoolean();
        helper.succeedWhen(() -> {
            sleep(5); // wall-clock time for the pre-login thread, see above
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
                if (packet instanceof ClientboundGameProfilePacket) {
                    refusedWentOn.set(true); // sticky: a failed attempt here is retried
                }
            }
            require(helper, !refusedWentOn.get(), "a refused login went on");
            helper.assertTrue(
                    allowedSeen.get(), "the allowed login never continued: " + allowed.trace());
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

    /**
     * Vanilla's order is verdict first, then the disconnect of an online session with the same
     * profile. A joiner the game would refuse (not whitelisted) must therefore never kick the
     * online player, although the verdict itself is postponed while plugins run.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void aRefusedJoinerNeverKicksTheOnlineSessionOfTheSameProfile(
            GameTestHelper helper) {
        if (!offlineLogins(helper)) {
            helper.fail("The test server must run offline for the login tests");
            return;
        }
        ServerPlayer online = mockPlayer(helper);
        String name = "SameProfile";
        online.setUUID(UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes()));
        var list = server(helper).getPlayerList();
        boolean whitelist = list.isUsingWhitelist();
        list.setUsingWhiteList(true); // the joiner is not on it: vanilla would refuse
        sent(online);
        Login joiner = Login.start(helper, name);
        AtomicBoolean continued = new AtomicBoolean();
        helper.succeedWhen(() -> {
            for (Object packet : joiner.poll()) {
                if (packet instanceof ClientboundGameProfilePacket) {
                    continued.set(true);
                }
            }
            helper.assertTrue(
                    continued.get(), "the postponed login never continued: " + joiner.trace());
            list.setUsingWhiteList(whitelist);
            boolean kicked =
                    sent(online).stream().anyMatch(p -> p instanceof ClientboundDisconnectPacket);
            require(helper, !kicked, "the online session was disconnected");
            require(
                    helper,
                    online.connection.getConnection().isConnected(),
                    "the online session lost its connection");
            list.remove(online);
        });
    }

    /**
     * A plugin that lets in a joiner the game refused (a banned or full-server VIP) while an online
     * session has the same profile: the old session is disconnected with the duplicate-login
     * message and removed, exactly as the game handles a duplicate login, and the newcomer goes on.
     */
    @GameTest(template = "empty")
    public static void aPluginAllowOverARefusalHandlesTheOnlineSessionLikeADuplicateLogin(
            GameTestHelper helper) {
        ServerPlayer online = mockPlayer(helper);
        var list = server(helper).getPlayerList();
        GameProfile profile = new GameProfile(online.getUUID(), "DupVip");
        Connection joiner = new Connection(PacketFlow.SERVERBOUND);
        LoginFlow.markRefusedAtLogin(joiner);
        Subscription subscription =
                loginHook().subscribe(event -> event.result(LoginResult.ALLOWED));
        try {
            sent(online);
            LoginFlow.LoginDecision decision =
                    LoginFlow.login(
                            list,
                            new InetSocketAddress("127.0.0.1", 1),
                            profile,
                            ClientInformation.createDefault(),
                            Component.translatable("multiplayer.disconnect.server_full"));
            require(helper, decision.refusal() == null, "the plugin's ALLOW was not honoured");
            Component refusal = LoginFlow.resolveDuplicate(list, profile, joiner);
            require(helper, refusal == null, "the newcomer was refused: " + refusal);
            boolean told =
                    sent(online).stream()
                            .anyMatch(p ->
                                    p instanceof ClientboundDisconnectPacket d
                                            && d.reason()
                                                    .getString()
                                                    .equals(
                                                            PlayerList
                                                                    .DUPLICATE_LOGIN_DISCONNECT_MESSAGE
                                                                    .getString()));
            require(helper, told, "the old session was not told it logged in elsewhere");
            require(
                    helper,
                    list.getPlayer(online.getUUID()) == null,
                    "the old session is still online");
            LoginFlow.placementFailed(decision.player());
        } finally {
            subscription.close();
        }
        helper.succeed();
    }

    /**
     * Malformed refusal JSON from a plugin never breaks the login: whatever it does to the message,
     * the hook returns a decision (a refusal with some text, or the game's verdict) and no
     * exception reaches the game.
     */
    @GameTest(template = "empty")
    public static void malformedRefusalJsonNeverBreaksTheLogin(GameTestHelper helper) {
        for (String bad :
                List.of(
                        "{not json",
                        "[1,2",
                        "{\"text\":",
                        "null",
                        "{\"translate\":{}}",
                        "\u0000")) {
            Subscription subscription =
                    loginHook()
                            .subscribe(event -> {
                                event.result(LoginResult.KICK_OTHER);
                                event.messageJson(bad);
                            });
            try {
                LoginFlow.LoginDecision decision =
                        LoginFlow.login(
                                server(helper).getPlayerList(),
                                new InetSocketAddress("127.0.0.1", 1),
                                new GameProfile(UUID.randomUUID(), "BadJson"),
                                ClientInformation.createDefault(),
                                null);
                require(helper, decision != null, "no decision for " + bad);
                require(helper, decision.player() != null, "no player for " + bad);
                LoginFlow.placementFailed(decision.player());
            } finally {
                subscription.close();
            }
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

    /**
     * A player in the list under an {@code eris-} name, which the hello fixture answers for (see
     * its quit check); the framework's own mock player has another name.
     */
    private static ServerPlayer namedPlayer(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        net.minecraft.server.network.CommonListenerCookie cookie =
                net.minecraft.server.network.CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-q-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        server(helper),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server(helper).getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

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

    /**
     * Quitting must not fail a hook handler. The quit handler of the Paper binding drops the
     * player's wrapper and the permission state, which asks for a command tree resend; the resend
     * used to run inline, send the tree to the player who was still in the list, evaluate {@code
     * canUse}, recreate the wrapper, ask again, and so on until a StackOverflowError that the hook
     * boundary logged as {@code A handler of hook player.quit failed}. Every log event is captured
     * while the player quits and the tree flush runs.
     */
    @GameTest(template = "empty", timeoutTicks = 400, batch = "eris_quit_hook_log")
    public static void quittingDoesNotFailTheQuitHook(GameTestHelper helper) {
        ServerPlayer player = namedPlayer(helper);
        List<String> failures = new CopyOnWriteArrayList<>();
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        Appender appender =
                new AbstractAppender(
                        "eris-quit-capture", (Filter) null, null, true, Property.EMPTY_ARRAY) {
                    @Override
                    public void append(LogEvent event) {
                        String message = event.getMessage().getFormattedMessage();
                        if (message.contains("failed; isolated")
                                || event.getThrown() instanceof StackOverflowError
                                || message.contains("quit-check " + player.getUUID())) {
                            failures.add(message);
                        }
                    }
                };
        appender.start();
        context.getConfiguration().getRootLogger().addAppender(appender, null, null);
        context.updateLoggers();
        // The appender goes away whatever happens: when the test succeeds, when an assertion
        // fails, when the quit throws and when the test times out.
        AtomicBoolean cleaned = new AtomicBoolean();
        Runnable cleanup =
                () -> {
                    if (cleaned.compareAndSet(false, true)) {
                        context.getConfiguration()
                                .getRootLogger()
                                .removeAppender("eris-quit-capture");
                        context.updateLoggers();
                        appender.stop();
                    }
                };
        try {
            server(helper).getPlayerList().remove(player);
            // A late caller: the plugin's own command run as the player who just left reaches the
            // binding's sender wrapping (Paper hands such a caller the player's own CraftPlayer).
            // It must not cache a wrapper that nothing would forget again.
            server(helper)
                    .getCommands()
                    .getDispatcher()
                    .execute("hello:hello", player.createCommandSourceStack());
        } catch (RuntimeException
                | Error
                | com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            cleanup.run();
            throw new RuntimeException(e);
        }
        helper.runAfterDelay(380, cleanup);
        // The resend is queued, so it needs a few ticks. The hello fixture's own check (an async
        // read of the binding's wrapper cache, a moment after the quit) must report the player
        // gone: a late caller must not have cached a wrapper again.
        helper.succeedWhen(() -> {
            List<String> broken =
                    failures.stream().filter(m -> !m.contains("listed=false")).toList();
            // A failed assertion is retried until the timeout, which reports it.
            helper.assertTrue(
                    broken.isEmpty(), "a hook failed or a wrapper leaked on quit: " + broken);
            if (failures.isEmpty()) {
                // The async scheduler hands the check to a pool thread: ticks pass faster than the
                // thread runs, so give it wall-clock time.
                try {
                    Thread.sleep(20);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            helper.assertTrue(
                    !failures.isEmpty(), "the quit check of the hello fixture is pending");
            cleanup.run();
        });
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
                            event.reasonJson("{\"text\":\"edited reason\"}");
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
                                event.leaveMessageJson("{\"text\":\"custom goodbye\"}");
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

    /** An empty or blank leave message suppresses the "left the game" broadcast. */
    @GameTest(template = "empty")
    public static void aBlankLeaveMessageSuppressesTheBroadcast(GameTestHelper helper) {
        for (String blank : List.of("\"\"", "{\"text\":\"\"}")) {
            ServerPlayer leaving = mockPlayer(helper);
            ServerPlayer watching = mockPlayer(helper);
            Subscription subscription =
                    kickHook()
                            .subscribe(event -> {
                                if (event.player().uuid().equals(leaving.getUUID())) {
                                    event.leaveMessageJson(blank);
                                }
                            });
            try {
                sent(watching);
                leaving.connection.disconnect(
                        Component.translatable("multiplayer.disconnect.kicked"));
                leaving.connection.onDisconnect(
                        new DisconnectionDetails(Component.literal("kicked in the test")));
                boolean broadcast =
                        sent(watching).stream()
                                .anyMatch(p -> p instanceof ClientboundSystemChatPacket);
                require(helper, !broadcast, "a broadcast was sent for leave message " + blank);
            } finally {
                subscription.close();
                server(helper).getPlayerList().remove(watching);
            }
        }
        helper.succeed();
    }

    /** A blank refusal message means the game's default text for the result. */
    @GameTest(template = "empty")
    public static void aBlankLoginMessageFallsBackToTheGamesDefault(GameTestHelper helper) {
        GameProfile profile = new GameProfile(UUID.randomUUID(), "BlankMsg");
        Subscription subscription =
                loginHook()
                        .subscribe(event -> {
                            event.result(LoginResult.KICK_WHITELIST);
                            event.messageJson("{\"text\":\"\"}");
                        });
        try {
            LoginFlow.LoginDecision decision =
                    LoginFlow.login(
                            server(helper).getPlayerList(),
                            new InetSocketAddress("127.0.0.1", 1),
                            profile,
                            ClientInformation.createDefault(),
                            null);
            require(helper, decision.refusal() != null, "no refusal");
            require(
                    helper,
                    decision.refusal().getContents()
                                    instanceof
                                    net.minecraft.network.chat.contents.TranslatableContents t
                            && t.getKey().equals("multiplayer.disconnect.not_whitelisted"),
                    "refusal: " + decision.refusal());
        } finally {
            subscription.close();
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

    private static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
