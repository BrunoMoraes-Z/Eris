// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.brms.eris.bridge.PlayerCommand;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.CommandMixinSupport;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import io.netty.channel.embedded.EmbeddedChannel;
import java.time.Instant;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSigningContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.ArgumentSignatures;
import net.minecraft.commands.arguments.MessageArgument;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.LastSeenMessages;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandSignedPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.CommandEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The typed-command hook (ADR-039 section 6) through the game's own packet handlers. Every test is
 * one synchronous body on the server thread.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class TypedCommandGameTests {

    private TypedCommandGameTests() {}

    /** What the probe commands ran with; "word:..." or "say:...:signed|unsigned". */
    private static final List<String> RAN = new ArrayList<>();

    private record Mock(ServerPlayer player, EmbeddedChannel channel) {}

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        return new ErisGameBridge(server(helper), System.getLogger("eris-test"));
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static Mock mock(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-t-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        server(helper),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        server(helper).getPlayerList().placeNewPlayer(connection, player, cookie);
        return new Mock(player, channel);
    }

    private static void remove(GameTestHelper helper, Mock mock) {
        server(helper).getPlayerList().remove(mock.player());
    }

    /** {@code erisprobe <word>} and the signable {@code erisprobesay <message>}. */
    private static void probes(GameTestHelper helper) {
        var dispatcher = server(helper).getCommands().getDispatcher();
        dispatcher.register(
                Commands.literal("erisprobe")
                        .then(
                                Commands.argument("word", StringArgumentType.greedyString())
                                        .executes(context -> {
                                            RAN.add(
                                                    "word:"
                                                            + StringArgumentType.getString(
                                                                    context, "word"));
                                            return 1;
                                        })));
        dispatcher.register(
                Commands.literal("erisprobesay")
                        .then(
                                Commands.argument("message", MessageArgument.message())
                                        .executes(context -> {
                                            CommandSigningContext signing =
                                                    context.getSource().getSigningContext();
                                            RAN.add(
                                                    "say:"
                                                            + MessageArgument.getMessage(
                                                                            context, "message")
                                                                    .getString()
                                                            + (signing.getArgument("message")
                                                                            == null
                                                                    ? ":unsigned"
                                                                    : ":signed"));
                                            return 1;
                                        })));
    }

    private static void type(Mock mock, boolean signed, String command) {
        if (signed) {
            mock.player()
                    .connection
                    .handleSignedChatCommand(
                            new ServerboundChatCommandSignedPacket(
                                    command,
                                    Instant.now(),
                                    0L,
                                    ArgumentSignatures.EMPTY,
                                    new LastSeenMessages.Update(0, new BitSet())));
        } else {
            mock.player().connection.handleChatCommand(new ServerboundChatCommandPacket(command));
        }
    }

    /** The commands {@code CommandEvent} saw while {@code body} ran. */
    private static List<String> commandEvents(Runnable body) {
        List<String> seen = new ArrayList<>();
        Consumer<CommandEvent> listener =
                event -> seen.add(event.getParseResults().getReader().getString());
        NeoForge.EVENT_BUS.addListener(listener);
        try {
            body.run();
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
        }
        return seen;
    }

    @GameTest(template = "empty")
    public static void theSwitchFollowsTheSubscribers(GameTestHelper helper) {
        require(
                helper,
                MixinAudit.isApplied("ServerGamePacketListenerImplCommandMixin"),
                "the command Mixin is not recorded");
        require(helper, CommandMixinSupport.typed() == null, "on before the bridge");
        ErisGameBridge bridge = bridge(helper);
        try {
            require(helper, CommandMixinSupport.typed() == null, "on with no subscriber");
            Subscription first = bridge.hooks().command().subscribe(event -> {});
            require(helper, CommandMixinSupport.typed() != null, "off with a subscriber");
            first.close();
            require(helper, CommandMixinSupport.typed() == null, "on after unsubscribing");
            bridge.hooks().command().subscribe(event -> {});
        } finally {
            bridge.close();
        }
        require(helper, CommandMixinSupport.typed() == null, "on after close");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void unsignedCommandsAreAllowedCancelledAndRewritten(GameTestHelper helper) {
        allowCancelRewrite(helper, false);
    }

    @GameTest(template = "empty")
    public static void signedCommandsAreAllowedCancelledAndRewritten(GameTestHelper helper) {
        allowCancelRewrite(helper, true);
    }

    private static void allowCancelRewrite(GameTestHelper helper, boolean signed) {
        probes(helper);
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        List<String> messages = new ArrayList<>();
        Subscription subscription =
                bridge.hooks()
                        .command()
                        .subscribe(event -> {
                            messages.add(event.message());
                            String message = event.message();
                            if (message.endsWith(" no")) {
                                event.cancelled(true);
                            } else if (message.endsWith(" swap")) {
                                event.message(message.substring(0, message.length() - 4) + "other");
                            }
                        });
        String path = signed ? "signed" : "unsigned";
        try {
            RAN.clear();
            List<String> events = commandEvents(() -> type(mock, signed, "erisprobe yes"));
            require(
                    helper,
                    messages.equals(List.of("/erisprobe yes"))
                            && RAN.equals(List.of("word:yes"))
                            && events.equals(List.of("erisprobe yes")),
                    path + " allow: " + messages + " " + RAN + " " + events);

            RAN.clear();
            events = commandEvents(() -> type(mock, signed, "erisprobe no"));
            require(
                    helper,
                    RAN.isEmpty() && events.isEmpty(),
                    path + " cancel: " + RAN + " " + events);

            RAN.clear();
            events = commandEvents(() -> type(mock, signed, "erisprobe swap"));
            require(
                    helper,
                    RAN.equals(List.of("word:other")) && events.equals(List.of("erisprobe other")),
                    path + " rewrite: " + RAN + " " + events);

            // A signable argument: typed it keeps the signing context's entry, rewritten not.
            RAN.clear();
            type(mock, signed, "erisprobesay hi");
            type(mock, signed, "erisprobesay swap");
            require(
                    helper,
                    RAN.equals(
                            List.of(
                                    signed ? "say:hi:signed" : "say:hi:unsigned",
                                    "say:other:unsigned")),
                    path + " signing context: " + RAN);
        } finally {
            subscription.close();
            bridge.close();
            remove(helper, mock);
        }
        helper.succeed();
    }

    /**
     * With secure profiles, an unsigned rewrite into a command that needs signatures is refused.
     */
    @GameTest(template = "empty")
    public static void aRewriteThatNeedsSignaturesIsRefusedOnTheUnsignedPath(
            GameTestHelper helper) {
        probes(helper);
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        ((ErisHooks) bridge.hooks()).typedCommands().secureProfiles = () -> true;
        Subscription subscription =
                bridge.hooks().command().subscribe(event -> event.message("/erisprobesay secret"));
        try {
            RAN.clear();
            mock.channel().outboundMessages().clear();
            List<String> events = commandEvents(() -> type(mock, false, "erisprobe x"));
            boolean refused =
                    mock.channel().outboundMessages().stream()
                            .anyMatch(packet ->
                                    packet instanceof ClientboundSystemChatPacket chat
                                            && chat.content()
                                                    .getString()
                                                    .equals(
                                                            net.minecraft.network.chat.Component
                                                                    .translatable(
                                                                            "chat.disabled.invalid_command_signature")
                                                                    .getString()));
            require(
                    helper,
                    RAN.isEmpty() && events.isEmpty() && refused,
                    "unsigned rewrite: " + RAN + " " + events + " refused=" + refused);
            type(mock, true, "erisprobe x");
            require(helper, RAN.equals(List.of("say:secret:unsigned")), "signed rewrite: " + RAN);
        } finally {
            subscription.close();
            bridge.close();
            remove(helper, mock);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void failingListenersAndEmptyRewritesDoNotEscape(GameTestHelper helper) {
        probes(helper);
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        Subscription first =
                bridge.hooks()
                        .command()
                        .subscribe(event -> {
                            if (event.message().endsWith(" no")) {
                                event.cancelled(true);
                            } else if (event.message().endsWith(" empty")) {
                                event.message("");
                            }
                        });
        Subscription second =
                bridge.hooks()
                        .command()
                        .subscribe(event -> {
                            throw new IllegalStateException("test listener");
                        });
        try {
            RAN.clear();
            type(mock, false, "erisprobe yes");
            type(mock, false, "erisprobe no");
            type(mock, false, "erisprobe empty");
            require(helper, RAN.equals(List.of("word:yes")), "ran: " + RAN);
        } finally {
            second.close();
            first.close();
            bridge.close();
            remove(helper, mock);
        }
        helper.succeed();
    }

    /** Only a player's own packets: not the console, a dispatch, a function source or a fake. */
    @GameTest(template = "empty")
    public static void onlyTypedCommandsOfRealPlayersFire(GameTestHelper helper) {
        probes(helper);
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        List<PlayerCommand> seen = new ArrayList<>();
        Subscription subscription = bridge.hooks().command().subscribe(seen::add);
        try {
            RAN.clear();
            CommandSourceStack console = server(helper).createCommandSourceStack();
            server(helper).getCommands().performPrefixedCommand(console, "erisprobe console");
            server(helper)
                    .getCommands()
                    .performPrefixedCommand(
                            mock.player().createCommandSourceStack(), "erisprobe dispatched");
            var fake =
                    FakePlayerFactory.get(
                            helper.getLevel(), new GameProfile(UUID.randomUUID(), "eris-t-fake"));
            require(
                    helper,
                    CommandMixinSupport.runsTyped(
                            CommandMixinSupport.typed(), fake, "erisprobe fake", null),
                    "a fake player's command was stopped");
            require(
                    helper,
                    seen.isEmpty() && RAN.equals(List.of("word:console", "word:dispatched")),
                    "fired " + seen.size() + " times, ran " + RAN);
        } finally {
            subscription.close();
            bridge.close();
            remove(helper, mock);
        }
        helper.succeed();
    }
}
