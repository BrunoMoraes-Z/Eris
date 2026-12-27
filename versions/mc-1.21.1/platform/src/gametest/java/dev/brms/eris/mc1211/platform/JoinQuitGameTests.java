// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.bridge.ErisGameBridge;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the join and quit lines (ADR-034 B): the Mixins hold the game's line while a
 * plugin subscribes, the Eris listeners deliver the final text, and with no subscriber the vanilla
 * calls run untouched. Real {@code placeNewPlayer} and disconnect calls over embedded channels;
 * what each player received is read from its channel.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class JoinQuitGameTests {

    private static final String CUSTOM = "{\"text\":\"custom line\"}";

    private JoinQuitGameTests() {}

    private static volatile List<String> lastRead = List.of();

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message + " (last chat read: " + lastRead + ")");
        }
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static ErisGameBridge bridge() {
        return PluginService.bridge();
    }

    /** A real {@code placeNewPlayer}: the joiner's own channel keeps what the server sent. */
    private static ServerPlayer join(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-j-" + id.toString().substring(0, 8)), false);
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

    /** The system chat lines a player received: the translation key, or the plain text. */
    @SuppressWarnings("removal")
    private static List<String> chat(ServerPlayer player) {
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.getConnection().channel();
        List<String> lines = new ArrayList<>();
        Object packet;
        while ((packet = channel.readOutbound()) != null) {
            if (packet instanceof ClientboundSystemChatPacket chat) {
                Component content = chat.content();
                lines.add(
                        content.getContents() instanceof TranslatableContents t
                                ? t.getKey()
                                : content.getString());
            }
        }
        lastRead = lines;
        return lines;
    }

    /** Every packet a player received, in order. */
    @SuppressWarnings("removal")
    private static List<Object> packets(ServerPlayer player) {
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.getConnection().channel();
        List<Object> all = new ArrayList<>();
        Object packet;
        while ((packet = channel.readOutbound()) != null) {
            all.add(packet);
        }
        return all;
    }

    private static boolean isLine(Object packet, String key) {
        return packet instanceof ClientboundSystemChatPacket chat
                && chat.content().getContents() instanceof TranslatableContents t
                && t.getKey().equals(key);
    }

    private static int indexOfLine(List<Object> packets, String key) {
        for (int i = 0; i < packets.size(); i++) {
            if (isLine(packets.get(i), key)) {
                return i;
            }
        }
        return -1;
    }

    private static int indexOf(List<Object> packets, Class<?> type) {
        for (int i = 0; i < packets.size(); i++) {
            if (type.isInstance(packets.get(i))) {
                return i;
            }
        }
        return -1;
    }

    /** The packet classes in order, system chat left out (plugins may chat of their own). */
    private static List<String> shape(List<Object> packets) {
        return packets.stream()
                .filter(p -> !(p instanceof ClientboundSystemChatPacket))
                .map(p -> p.getClass().getSimpleName())
                .toList();
    }

    /**
     * How often {@code line} (a translation key or plain text) was received. The server of the
     * GameTests runs test plugins that may chat on join, so the tests count their own lines.
     */
    private static int count(List<String> lines, String line) {
        return (int) lines.stream().filter(line::equals).count();
    }

    /** None of the lines the tests provoke was received. */
    private static boolean silent(List<String> lines) {
        return lines.stream()
                .noneMatch(l ->
                        l.startsWith("multiplayer.player.")
                                || l.equals("custom line")
                                || l.equals("kick goodbye"));
    }

    private static boolean once(List<String> lines, String line) {
        return count(lines, line) == 1;
    }

    private static void leave(ServerPlayer player) {
        player.connection.onDisconnect(new DisconnectionDetails(Component.literal("test leaves")));
    }

    // --- mixins ------------------------------------------------------------------------------

    @GameTest(template = "empty")
    public static void joinAndQuitMixinsApplied(GameTestHelper helper) {
        for (String mixin : List.of("PlayerListJoinMixin", "ServerGamePacketListenerImplMixin")) {
            require(
                    helper,
                    MixinAudit.isApplied(mixin),
                    mixin + " was not applied: " + MixinAudit.describe());
        }
        helper.succeed();
    }

    /** A second bridge, as the command tests build, must not switch off the running one's hooks. */
    @GameTest(template = "empty")
    public static void anotherBridgeLeavesTheSwitchesOfTheRunningOne(GameTestHelper helper) {
        Subscription join = bridge().hooks().join().subscribe(event -> {});
        Subscription quit = bridge().hooks().quit().subscribe(event -> {});
        try {
            ErisGameBridge other =
                    new ErisGameBridge(
                            helper.getLevel().getServer(), System.getLogger("eris-test"));
            try {
                other.hooks().join().subscribe(event -> {}).close();
                other.hooks().quit().subscribe(event -> {}).close();
                require(helper, PlatformHooks.JOIN.active(), "JOIN went off with a subscription");
                require(helper, PlatformHooks.QUIT.active(), "QUIT went off with a subscription");
            } finally {
                other.close();
            }
            require(helper, PlatformHooks.RESPAWN.active(), "RESPAWN went off with the bridge");
            require(helper, PlatformHooks.JOIN.active(), "JOIN went off with the bridge");
            require(helper, PlatformHooks.QUIT.active(), "QUIT went off with the bridge");
        } finally {
            join.close();
            quit.close();
        }
        helper.succeed();
    }

    /** The hook flags follow the subscriptions: off with none. */
    @GameTest(template = "empty")
    public static void flagsFollowSubscriptions(GameTestHelper helper) {
        // The Paper binding of the test server already subscribes; start from off.
        PlatformHooks.JOIN.setActive(false);
        PlatformHooks.QUIT.setActive(false);
        Subscription join = bridge().hooks().join().subscribe(event -> {});
        Subscription quit = bridge().hooks().quit().subscribe(event -> {});
        try {
            require(helper, PlatformHooks.JOIN.active(), "JOIN is off with a subscriber");
            require(helper, PlatformHooks.QUIT.active(), "QUIT is off with a subscriber");
        } finally {
            join.close();
            quit.close();
        }
        require(
                helper,
                PlatformHooks.JOIN.active() == bridge().hooks().join().hasSubscribers(),
                "JOIN does not follow the subscribers");
        require(
                helper,
                PlatformHooks.QUIT.active() == bridge().hooks().quit().hasSubscribers(),
                "QUIT does not follow the subscribers");
        helper.succeed();
    }

    // --- join --------------------------------------------------------------------------------

    /** No subscriber: the vanilla line, once, before the joiner is in the list; none for them. */
    @GameTest(template = "empty")
    public static void withoutSubscribersTheJoinLineIsVanilla(GameTestHelper helper) {
        // What a server without plugins has: the flag is off, the subscribers do not matter.
        PlatformHooks.JOIN.setActive(false);
        ServerPlayer watching = join(helper);
        chat(watching);
        ServerPlayer joiner = join(helper);
        try {
            List<String> heard = chat(watching);
            require(
                    helper,
                    once(heard, "multiplayer.player.joined"),
                    "the watcher did not get the vanilla line exactly once: " + heard);
            require(
                    helper,
                    count(chat(joiner), "multiplayer.player.joined") == 0,
                    "the joiner heard a line, as not in vanilla");
            require(helper, !ErisJoinState.anyHeld(), "a line is held");
        } finally {
            PlatformHooks.JOIN.setActive(true);
            server(helper).getPlayerList().remove(joiner);
            server(helper).getPlayerList().remove(watching);
        }
        helper.succeed();
    }

    /** A subscriber that changes nothing: the joiner now hears the default line too (Paper). */
    @GameTest(template = "empty")
    public static void theJoinerReceivesTheJoinLine(GameTestHelper helper) {
        ServerPlayer watching = join(helper);
        chat(watching);
        AtomicReference<String> defaultJson = new AtomicReference<>();
        Subscription subscription =
                bridge().hooks()
                        .join()
                        .subscribe(event -> defaultJson.set(event.joinMessageJson()));
        ServerPlayer joiner = null;
        try {
            joiner = join(helper);
            require(
                    helper,
                    defaultJson.get() != null
                            && defaultJson.get().contains("multiplayer.player.joined"),
                    "default json: " + defaultJson.get());
            require(
                    helper,
                    once(chat(joiner), "multiplayer.player.joined"),
                    "the joiner did not get the line once");
            require(
                    helper,
                    once(chat(watching), "multiplayer.player.joined"),
                    "the watcher did not get the line once");
            require(helper, !ErisJoinState.anyHeld(), "a line is held");
        } finally {
            subscription.close();
            if (joiner != null) {
                server(helper).getPlayerList().remove(joiner);
            }
            server(helper).getPlayerList().remove(watching);
        }
        helper.succeed();
    }

    /** A custom message replaces the line for everybody, the joiner included, and only once. */
    @GameTest(template = "empty")
    public static void aCustomJoinMessageReachesEveryone(GameTestHelper helper) {
        ServerPlayer watching = join(helper);
        chat(watching);
        Subscription subscription =
                bridge().hooks().join().subscribe(event -> event.joinMessageJson(CUSTOM));
        ServerPlayer joiner = null;
        try {
            joiner = join(helper);
            require(helper, once(chat(joiner), "custom line"), "joiner did not hear it");
            require(helper, once(chat(watching), "custom line"), "watcher did not hear it");
            require(helper, !ErisJoinState.anyHeld(), "a line is held");
        } finally {
            subscription.close();
            if (joiner != null) {
                server(helper).getPlayerList().remove(joiner);
            }
            server(helper).getPlayerList().remove(watching);
        }
        helper.succeed();
    }

    /** Null, an empty string and an empty component all mean: nothing is sent. */
    @GameTest(template = "empty")
    public static void aNullOrBlankJoinMessageSendsNothing(GameTestHelper helper) {
        for (String blank : java.util.Arrays.asList(null, "", "  ", "\"\"", "{\"text\":\"\"}")) {
            ServerPlayer watching = join(helper);
            chat(watching);
            Subscription subscription =
                    bridge().hooks().join().subscribe(event -> event.joinMessageJson(blank));
            ServerPlayer joiner = null;
            try {
                joiner = join(helper);
                require(helper, silent(chat(joiner)), "joiner heard a line for " + blank);
                require(helper, silent(chat(watching)), "watcher heard a line for " + blank);
                require(helper, !ErisJoinState.anyHeld(), "a line is held for " + blank);
            } finally {
                subscription.close();
                if (joiner != null) {
                    server(helper).getPlayerList().remove(joiner);
                }
                server(helper).getPlayerList().remove(watching);
            }
        }
        helper.succeed();
    }

    // --- quit --------------------------------------------------------------------------------

    /** No subscriber: the vanilla line, once; nothing is held. */
    @GameTest(template = "empty")
    public static void withoutSubscribersTheQuitLineIsVanilla(GameTestHelper helper) {
        PlatformHooks.QUIT.setActive(false);
        ServerPlayer leaving = join(helper);
        ServerPlayer watching = join(helper);
        chat(watching);
        chat(leaving);
        try {
            leave(leaving);
            List<String> heard = chat(watching);
            require(
                    helper,
                    once(heard, "multiplayer.player.left"),
                    "the watcher did not get the vanilla line exactly once: " + heard);
            require(helper, !ErisJoinState.anyHeld(), "a line is held");
        } finally {
            PlatformHooks.QUIT.setActive(true);
            server(helper).getPlayerList().remove(watching);
        }
        helper.succeed();
    }

    /**
     * A subscriber that changes nothing: the remaining players hear the default, not the leaver.
     */
    @GameTest(template = "empty")
    public static void theQuitDefaultReachesTheRemainingPlayers(GameTestHelper helper) {
        ServerPlayer leaving = join(helper);
        ServerPlayer watching = join(helper);
        chat(watching);
        chat(leaving);
        chat(leaving);
        AtomicReference<String> defaultJson = new AtomicReference<>();
        Subscription subscription =
                bridge().hooks()
                        .quit()
                        .subscribe(event -> defaultJson.set(event.quitMessageJson()));
        try {
            leave(leaving);
            require(
                    helper,
                    defaultJson.get() != null
                            && defaultJson.get().contains("multiplayer.player.left"),
                    "default json: " + defaultJson.get());
            require(
                    helper,
                    once(chat(watching), "multiplayer.player.left"),
                    "the watcher did not get the line once");
            require(helper, silent(chat(leaving)), "the leaver got the line");
            require(helper, !ErisJoinState.anyHeld(), "a line is held");
        } finally {
            subscription.close();
            server(helper).getPlayerList().remove(watching);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aCustomQuitMessageReachesTheRemainingPlayers(GameTestHelper helper) {
        ServerPlayer leaving = join(helper);
        ServerPlayer watching = join(helper);
        chat(watching);
        chat(leaving);
        chat(leaving);
        Subscription subscription =
                bridge().hooks().quit().subscribe(event -> event.quitMessageJson(CUSTOM));
        try {
            leave(leaving);
            require(
                    helper,
                    once(chat(watching), "custom line"),
                    "the watcher did not hear the custom line once");
            require(helper, silent(chat(leaving)), "the leaver got the line");
            require(helper, !ErisJoinState.anyHeld(), "a line is held");
        } finally {
            subscription.close();
            server(helper).getPlayerList().remove(watching);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aNullOrBlankQuitMessageSendsNothing(GameTestHelper helper) {
        for (String blank : java.util.Arrays.asList(null, "", "\"\"", "{\"text\":\"\"}")) {
            ServerPlayer leaving = join(helper);
            ServerPlayer watching = join(helper);
            chat(watching);
            chat(leaving);
            Subscription subscription =
                    bridge().hooks().quit().subscribe(event -> event.quitMessageJson(blank));
            try {
                leave(leaving);
                require(helper, silent(chat(watching)), "a line was sent for " + blank);
                require(helper, !ErisJoinState.anyHeld(), "a line is held for " + blank);
            } finally {
                subscription.close();
                server(helper).getPlayerList().remove(watching);
            }
        }
        helper.succeed();
    }

    /** The quit hook sees the kick leave message as its default (Paper). */
    @GameTest(template = "empty")
    public static void theKickLeaveMessageIsTheQuitDefault(GameTestHelper helper) {
        ServerPlayer leaving = join(helper);
        ServerPlayer watching = join(helper);
        chat(watching);
        chat(leaving);
        AtomicReference<String> defaultJson = new AtomicReference<>();
        Subscription kick =
                bridge().hooks()
                        .kick()
                        .subscribe(event -> {
                            if (event.player().uuid().equals(leaving.getUUID())) {
                                event.leaveMessageJson("{\"text\":\"kick goodbye\"}");
                            }
                        });
        Subscription quit =
                bridge().hooks()
                        .quit()
                        .subscribe(event -> defaultJson.set(event.quitMessageJson()));
        try {
            // The disconnect runs the whole removal inline on the server thread.
            leaving.connection.disconnect(Component.translatable("multiplayer.disconnect.kicked"));
            require(
                    helper,
                    defaultJson.get() != null && defaultJson.get().contains("kick goodbye"),
                    "quit default: " + defaultJson.get());
            require(
                    helper,
                    once(chat(watching), "kick goodbye"),
                    "the watcher did not hear the kick leave message once");
            require(helper, !ErisJoinState.anyHeld(), "a line is held");
        } finally {
            kick.close();
            quit.close();
            server(helper).getPlayerList().remove(watching);
        }
        helper.succeed();
    }

    /** A quit handler has the last word over the kick leave message (Paper build 133). */
    @GameTest(template = "empty")
    public static void theQuitHandlerOverridesTheKickLeaveMessage(GameTestHelper helper) {
        ServerPlayer leaving = join(helper);
        ServerPlayer watching = join(helper);
        chat(watching);
        chat(leaving);
        Subscription kick =
                bridge().hooks()
                        .kick()
                        .subscribe(event -> {
                            if (event.player().uuid().equals(leaving.getUUID())) {
                                event.leaveMessageJson("{\"text\":\"kick goodbye\"}");
                            }
                        });
        Subscription quit =
                bridge().hooks().quit().subscribe(event -> event.quitMessageJson(CUSTOM));
        try {
            // The disconnect runs the whole removal inline on the server thread.
            leaving.connection.disconnect(Component.translatable("multiplayer.disconnect.kicked"));
            require(
                    helper,
                    once(chat(watching), "custom line"),
                    "the quit handler did not win over the kick message");
        } finally {
            kick.close();
            quit.close();
            server(helper).getPlayerList().remove(watching);
        }
        helper.succeed();
    }

    /** A blank kick leave message stays blank as the default: nothing is sent unless changed. */
    @GameTest(template = "empty")
    public static void aBlankKickLeaveMessageSendsNothing(GameTestHelper helper) {
        ServerPlayer leaving = join(helper);
        ServerPlayer watching = join(helper);
        chat(watching);
        chat(leaving);
        Subscription kick =
                bridge().hooks()
                        .kick()
                        .subscribe(event -> {
                            if (event.player().uuid().equals(leaving.getUUID())) {
                                event.leaveMessageJson("\"\"");
                            }
                        });
        Subscription quit = bridge().hooks().quit().subscribe(event -> {});
        try {
            // The disconnect runs the whole removal inline on the server thread.
            leaving.connection.disconnect(Component.translatable("multiplayer.disconnect.kicked"));
            require(helper, silent(chat(watching)), "a line was sent");
            require(helper, !ErisJoinState.anyHeld(), "a line is held");
        } finally {
            kick.close();
            quit.close();
            server(helper).getPlayerList().remove(watching);
        }
        helper.succeed();
    }

    /** The configuration round trip goes through the same method and sends the line once. */
    @GameTest(template = "empty")
    public static void theConfigurationRoundTripSendsTheQuitLineOnce(GameTestHelper helper) {
        ServerPlayer leaving = join(helper);
        ServerPlayer watching = join(helper);
        chat(watching);
        Subscription quit =
                bridge().hooks().quit().subscribe(event -> event.quitMessageJson(CUSTOM));
        try {
            try {
                leaving.connection.switchToConfig();
            } catch (RuntimeException e) {
                // The mock connection may refuse the protocol switch after the removal ran.
            }
            require(
                    helper,
                    once(chat(watching), "custom line"),
                    "the watcher did not hear the line once");
            require(helper, !ErisJoinState.anyHeld(), "a line is held");
        } finally {
            quit.close();
            server(helper).getPlayerList().remove(watching);
        }
        helper.succeed();
    }

    // --- packets -----------------------------------------------------------------------------

    /**
     * The flag is what moves the join line: off, the line goes out before the joiner is in the list
     * (before the player-info broadcast, the vanilla time); on, after it. Every other packet of the
     * watcher and of the joiner is the same in both modes.
     */
    @GameTest(template = "empty")
    public static void theJoinFlagMovesOnlyTheLine(GameTestHelper helper) {
        List<List<String>> watcherShapes = new ArrayList<>();
        List<List<String>> joinerShapes = new ArrayList<>();
        for (boolean on : new boolean[] {false, true}) {
            PlatformHooks.JOIN.setActive(on);
            ServerPlayer watching = join(helper);
            packets(watching);
            ServerPlayer joiner = join(helper);
            try {
                List<Object> seen = packets(watching);
                int line = indexOfLine(seen, "multiplayer.player.joined");
                int info = indexOf(seen, ClientboundPlayerInfoUpdatePacket.class);
                require(helper, line >= 0 && info >= 0, "missing packet, JOIN " + on);
                require(
                        helper,
                        on ? line > info : line < info,
                        "JOIN " + on + ": line at " + line + ", player info at " + info);
                watcherShapes.add(shape(seen));
                joinerShapes.add(shape(packets(joiner)));
            } finally {
                PlatformHooks.JOIN.setActive(true);
                server(helper).getPlayerList().remove(joiner);
                server(helper).getPlayerList().remove(watching);
            }
        }
        require(
                helper,
                watcherShapes.get(0).equals(watcherShapes.get(1)),
                "watcher packets differ: " + watcherShapes);
        require(
                helper,
                joinerShapes.get(0).equals(joinerShapes.get(1)),
                "joiner packets differ: " + joinerShapes);
        helper.succeed();
    }

    /** The quit line stays before the player-info removal in both modes; nothing else moves. */
    @GameTest(template = "empty")
    public static void theQuitFlagMovesOnlyTheLine(GameTestHelper helper) {
        List<List<String>> shapes = new ArrayList<>();
        for (boolean on : new boolean[] {false, true}) {
            PlatformHooks.QUIT.setActive(on);
            ServerPlayer leaving = join(helper);
            ServerPlayer watching = join(helper);
            packets(watching);
            try {
                leave(leaving);
                List<Object> seen = packets(watching);
                int line = indexOfLine(seen, "multiplayer.player.left");
                int removal = indexOf(seen, ClientboundPlayerInfoRemovePacket.class);
                require(helper, line >= 0 && removal >= 0, "missing packet, QUIT " + on);
                require(
                        helper,
                        line < removal,
                        "QUIT " + on + ": line at " + line + ", info removal at " + removal);
                shapes.add(shape(seen));
            } finally {
                PlatformHooks.QUIT.setActive(true);
                server(helper).getPlayerList().remove(watching);
            }
        }
        require(helper, shapes.get(0).equals(shapes.get(1)), "watcher packets differ: " + shapes);
        helper.succeed();
    }
}
