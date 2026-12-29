// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import dev.brms.eris.bridge.PlayerTabComplete;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.UnknownCommand;
import dev.brms.eris.mc1211.platform.ClientPacketMixinSupport;
import dev.brms.eris.mc1211.platform.CommandMixinSupport;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.MixinAudit;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundCommandSuggestionsPacket;
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the unknown command and suggestion hooks of ADR-070. The hooks are global, so
 * they run in their own batch.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class CommandEventGameTests {

    private static final String BATCH = "eris_command_events";

    // Holds its subscriptions over several ticks, so it must not run beside the other tests.
    private static final String SLOW_BATCH = "eris_command_events_slow";

    private CommandEventGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    /** A source that keeps what it is told. */
    private static final class Recorder implements CommandSource {
        final List<Component> messages = new ArrayList<>();

        @Override
        public void sendSystemMessage(Component message) {
            messages.add(message);
        }

        @Override
        public boolean acceptsSuccess() {
            return true;
        }

        @Override
        public boolean acceptsFailure() {
            return true;
        }

        @Override
        public boolean shouldInformAdmins() {
            return false;
        }
    }

    private static List<Component> run(CommandSourceStack source, Recorder recorder, String line) {
        recorder.messages.clear();
        source.getServer().getCommands().performPrefixedCommand(source, line);
        return List.copyOf(recorder.messages);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void anUnknownCommandCanBeAnsweredByAPlugin(GameTestHelper helper) {
        require(helper, MixinAudit.isApplied("CommandsMixin"), "CommandsMixin was not applied");
        require(
                helper,
                MixinAudit.isApplied("CommandSourceStackAccess"),
                "CommandSourceStackAccess was not applied");
        ErisGameBridge bridge = bridge(helper);
        Recorder recorder = new Recorder();
        CommandSourceStack source =
                helper.getLevel().getServer().createCommandSourceStack().withSource(recorder);
        require(helper, CommandMixinSupport.unknown() == null, "on without listeners");
        List<Component> unknown = run(source, recorder, "erisnothing");
        List<Component> badArgument = run(source, recorder, "time set erisbadtime");
        require(helper, unknown.size() == 2 && badArgument.size() == 2, "game " + badArgument);

        List<String> seen = new ArrayList<>();
        var hook = bridge.commands().unknownCommand();
        try (Subscription s = hook.subscribe(c -> seen.add(c.line() + " " + c.messageJson()))) {
            require(helper, run(source, recorder, "erisnothing").equals(unknown), "untouched");
            require(
                    helper,
                    run(source, recorder, "/time set erisbadtime").equals(badArgument),
                    "untouched argument error " + recorder.messages);
            require(helper, seen.size() == 2, "asked once each: " + seen);
            require(
                    helper,
                    seen.get(1).startsWith("time set erisbadtime {")
                            && seen.get(1).contains("command.context.here")
                            && seen.get(1).contains("\"color\":\"red\""),
                    "one message with both lines: " + seen.get(1));
            seen.clear();
            run(source, recorder, "help");
            require(helper, seen.isEmpty(), "a command that parses asks nobody: " + seen);
        }
        Consumer<UnknownCommand> edit = c -> c.messageJson("{\"text\":\"nope\"}");
        try (Subscription s = hook.subscribe(edit)) {
            List<Component> told = run(source, recorder, "erisnothing");
            require(helper, told.equals(List.of(Component.literal("nope"))), "edited " + told);
            require(
                    helper,
                    run(source.withSuppressedOutput(), recorder, "erisnothing").isEmpty(),
                    "a silent source is told nothing: " + recorder.messages);
        }
        try (Subscription s = hook.subscribe(c -> c.messageJson(null))) {
            require(helper, run(source, recorder, "erisnothing").isEmpty(), "say nothing");
        }
        // A command run from the event is answered on its own, between the two of the outer one.
        try (Subscription s =
                hook.subscribe(c -> {
                    if (c.line().equals("erisouter")) {
                        source.getServer()
                                .getCommands()
                                .performPrefixedCommand(source, "erisinner");
                        c.messageJson("{\"text\":\"outer\"}");
                    }
                })) {
            List<Component> told = run(source, recorder, "erisouter");
            require(
                    helper,
                    told.size() == 3 && told.get(2).equals(Component.literal("outer")),
                    "nested " + told);
        }
        try (Subscription s =
                hook.subscribe(c -> {
                    throw new IllegalStateException("boom");
                })) {
            require(helper, run(source, recorder, "erisnothing").equals(unknown), "throwing");
        }
        seen.clear();
        try (Subscription s = hook.subscribe(c -> seen.add(c.line()))) {
            CommandSourceStack fake =
                    source.withEntity(FakePlayerFactory.getMinecraft(helper.getLevel()));
            require(helper, run(fake, recorder, "erisnothing").size() == 2, "fake " + seen);
            require(helper, seen.isEmpty(), "a fake player asks nobody: " + seen);
        }
        require(helper, CommandMixinSupport.unknown() == null, "off without listeners");
        helper.succeed();
    }

    private record Mock(ServerPlayer player, EmbeddedChannel channel) {}

    private static Mock mock(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-s-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return new Mock(player, channel);
    }

    private static ClientboundCommandSuggestionsPacket answer(Mock mock, int id) {
        mock.channel().runPendingTasks();
        for (Object packet : mock.channel().outboundMessages()) {
            if (packet instanceof ClientboundCommandSuggestionsPacket suggestions
                    && suggestions.id() == id) {
                return suggestions;
            }
        }
        return null;
    }

    /** From the server thread, as after the game queued the packet. */
    private static ClientboundCommandSuggestionsPacket ask(Mock mock, String line) {
        mock.channel().outboundMessages().clear();
        mock.player()
                .connection
                .handleCustomCommandSuggestions(new ServerboundCommandSuggestionPacket(7, line));
        return answer(mock, 7);
    }

    private static List<String> texts(ClientboundCommandSuggestionsPacket packet) {
        return packet.suggestions().stream().map(entry -> entry.text()).toList();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void offeredSuggestionsCanBeChanged(GameTestHelper helper) {
        require(
                helper,
                MixinAudit.isApplied("ServerGamePacketListenerImplClientMixin"),
                "ServerGamePacketListenerImplClientMixin was not applied");
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        var hook = bridge.hooks().suggestions();
        try {
            require(helper, ClientPacketMixinSupport.offers() == null, "on without listeners");
            var game = ask(mock, "/gam");
            var empty = ask(mock, "/erisnothing ");
            require(helper, game != null && empty != null && texts(empty).isEmpty(), "game");

            List<String> seen = new ArrayList<>();
            try (Subscription s =
                    hook.subscribe(o ->
                            seen.add(
                                    o.line()
                                            + " "
                                            + o.start()
                                            + "+"
                                            + o.length()
                                            + " "
                                            + o.entries().size()
                                            + " "
                                            + o.cancelled()))) {
                require(helper, game.equals(ask(mock, "/gam")), "untouched packet");
                // Cancelled from the start when empty, and the game's empty packet still goes out.
                require(helper, empty.equals(ask(mock, "/erisnothing ")), "untouched empty");
                require(
                        helper,
                        seen.equals(
                                List.of(
                                        "/gam 1+3 " + texts(game).size() + " false",
                                        "/erisnothing  0+0 0 true")),
                        "seen " + seen);
            }
            try (Subscription s =
                    hook.subscribe(o -> {
                        o.entries().clear();
                        o.entries()
                                .add(
                                        new dev.brms.eris.bridge.Suggestions.Entry(
                                                "zed", "{\"text\":\"tip\"}"));
                        o.entries().add(new dev.brms.eris.bridge.Suggestions.Entry("abc", null));
                        o.range(1, 1);
                    })) {
                var edited = ask(mock, "/gam");
                require(helper, texts(edited).equals(List.of("zed", "abc")), "" + edited);
                require(helper, edited.start() == 1 && edited.length() == 1, "range " + edited);
                require(
                        helper,
                        edited.suggestions()
                                .get(0)
                                .tooltip()
                                .equals(java.util.Optional.of(Component.literal("tip"))),
                        "tooltip " + edited);
            }
            try (Subscription s = hook.subscribe(o -> o.cancelled(true))) {
                require(helper, ask(mock, "/gam") == null, "cancelled");
            }
            try (Subscription s =
                    hook.subscribe(o -> {
                        throw new IllegalStateException("boom");
                    })) {
                require(helper, game.equals(ask(mock, "/gam")), "a failing listener");
            }
            require(helper, ClientPacketMixinSupport.offers() == null, "off without listeners");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(mock.player());
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = SLOW_BATCH, timeoutTicks = 200)
    public static void suggestionsFromOtherThreadsReachThePlugins(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        // As a mod whose provider completes on a thread of its own.
        helper.getLevel()
                .getServer()
                .getCommands()
                .getDispatcher()
                .register(
                        Commands.literal("erisgametestlate")
                                .then(
                                        Commands.argument("a", StringArgumentType.word())
                                                .suggests((context, builder) -> later(builder))));
        Mock mock = mock(helper);
        Thread serverThread = Thread.currentThread();
        List<String> seen = new java.util.concurrent.CopyOnWriteArrayList<>();
        Subscription offered =
                bridge.hooks()
                        .suggestions()
                        .subscribe(o -> {
                            seen.add(
                                    o.line()
                                            + (Thread.currentThread() == serverThread
                                                    ? " server"
                                                    : " other"));
                            o.entries()
                                    .add(new dev.brms.eris.bridge.Suggestions.Entry("more", null));
                        });
        Subscription completion =
                bridge.hooks()
                        .tabComplete()
                        .subscribe(request -> {
                            if (request.buffer().startsWith("/erisanswered ")) {
                                request.completions(
                                        List.of(new PlayerTabComplete.Completion("one", null)));
                                request.handled(true);
                            }
                        });
        mock.channel().outboundMessages().clear();
        mock.player()
                .connection
                .handleCustomCommandSuggestions(
                        new ServerboundCommandSuggestionPacket(1, "/erisgametestlate "));
        // A request from the network thread that AsyncTabCompleteEvent answers itself.
        Thread network =
                new Thread(() ->
                        mock.player()
                                .connection
                                .handleCustomCommandSuggestions(
                                        new ServerboundCommandSuggestionPacket(
                                                2, "/erisanswered ")));
        network.start();
        helper.runAfterDelay(
                40,
                () -> {
                    try {
                        var late = answer(mock, 1);
                        var answered = answer(mock, 2);
                        require(
                                helper,
                                late != null && texts(late).equals(List.of("late", "more")),
                                "late " + late);
                        require(
                                helper,
                                answered != null && texts(answered).equals(List.of("one", "more")),
                                "answered " + answered);
                        require(
                                helper,
                                seen.contains("/erisgametestlate  server")
                                        && seen.contains("/erisanswered  other")
                                        && seen.size() == 2,
                                "threads " + seen);
                    } finally {
                        offered.close();
                        completion.close();
                        helper.getLevel().getServer().getPlayerList().remove(mock.player());
                    }
                    helper.succeed();
                });
    }

    private static java.util.concurrent.CompletableFuture<Suggestions> later(
            SuggestionsBuilder builder) {
        var future = new java.util.concurrent.CompletableFuture<Suggestions>();
        new Thread(() -> future.complete(builder.suggest("late").build())).start();
        return future;
    }
}
