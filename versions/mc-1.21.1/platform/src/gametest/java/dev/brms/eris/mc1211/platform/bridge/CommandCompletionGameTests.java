// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.context.ParsedCommandNode;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import dev.brms.eris.api.permission.ErisPermissions;
import dev.brms.eris.bridge.CommandCompletionRequest;
import dev.brms.eris.bridge.CommandHandler;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.command.ErisCommandDispatcher;
import dev.brms.eris.mc1211.platform.command.ErisNode;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.synchronization.SuggestionProviders;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundCommandSuggestionsPacket;
import net.minecraft.network.protocol.game.ClientboundCommandsPacket;
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Argument completion of plugin commands (ADR-041, platform half). Command nodes are permanent, so
 * every test uses labels of its own.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CommandCompletionGameTests {

    private CommandCompletionGameTests() {}

    /** A handler that records its requests and answers what {@code answer} says. */
    private static final class Recording implements CommandHandler {
        final List<CommandCompletionRequest> requests = new ArrayList<>();
        final List<Thread> threads = new ArrayList<>();
        private final Function<CommandCompletionRequest, List<String>> answer;
        private final boolean visible;

        Recording(boolean visible, Function<CommandCompletionRequest, List<String>> answer) {
            this.visible = visible;
            this.answer = answer;
        }

        Recording(String... words) {
            this(true, request -> List.of(words));
        }

        @Override
        public boolean execute(CommandSenderBridge sender, String label, String[] args) {
            return true;
        }

        @Override
        public boolean testPermissionSilent(CommandSenderBridge sender) {
            return visible;
        }

        @Override
        public List<String> complete(CommandSenderBridge sender, CommandCompletionRequest request) {
            requests.add(request);
            threads.add(Thread.currentThread());
            return answer.apply(request);
        }
    }

    private record Mock(ServerPlayer player, EmbeddedChannel channel) {}

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static CommandDispatcher<CommandSourceStack> dispatcher(GameTestHelper helper) {
        return server(helper).getCommands().getDispatcher();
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
                        new GameProfile(id, "eris-c-" + id.toString().substring(0, 8)), false);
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

    private static CommandSourceStack op(Mock mock) {
        return mock.player().createCommandSourceStack().withPermission(4);
    }

    /** Parsed as the packet handler parses it: the slash stays in the input, and is skipped. */
    private static ParseResults<CommandSourceStack> parse(
            CommandDispatcher<CommandSourceStack> dispatcher,
            CommandSourceStack source,
            String line) {
        StringReader reader = new StringReader(line);
        if (reader.canRead() && reader.peek() == '/') {
            reader.skip();
        }
        return dispatcher.parse(reader, source);
    }

    private static Suggestions complete(
            CommandDispatcher<CommandSourceStack> dispatcher,
            CommandSourceStack source,
            String line) {
        CompletableFuture<Suggestions> future =
                dispatcher.getCompletionSuggestions(parse(dispatcher, source, line));
        if (!future.isDone() || future.isCompletedExceptionally()) {
            throw new GameTestAssertException("No immediate answer on the server thread: " + line);
        }
        return future.join();
    }

    private static List<String> texts(Suggestions suggestions) {
        return suggestions.getList().stream().map(Suggestion::getText).toList();
    }

    @GameTest(template = "empty")
    public static void theRequestAndTheAnswerOfACompletion(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        Recording handler =
                new Recording(
                        true, request -> java.util.Arrays.asList("beta", null, "alpha", "alpha"));
        Subscription registration =
                bridge.commands().register("eriscmpl", List.of("cp:eriscmpl"), handler);
        try {
            CommandSourceStack source = op(mock);
            String[][] cases = {
                // line, label, arguments
                {"/eriscmpl ", "eriscmpl", ""},
                {"/eriscmpl a", "eriscmpl", "a"},
                {"/eriscmpl a  b", "eriscmpl", "a  b"},
                {"/cp:eriscmpl a", "cp:eriscmpl", "a"},
                {"eriscmpl x ", "eriscmpl", "x "},
            };
            for (String[] line : cases) {
                handler.requests.clear();
                Suggestions answer = complete(dispatcher(helper), source, line[0]);
                require(helper, handler.requests.size() == 1, "not asked once: " + line[0]);
                CommandCompletionRequest request = handler.requests.get(0);
                LocationRecord at = request.position();
                require(
                        helper,
                        request.label().equals(line[1])
                                && request.arguments().equals(line[2])
                                && request.buffer().equals(line[0]),
                        "request of '" + line[0] + "': " + request);
                require(
                        helper,
                        at.worldKey().equals("minecraft:overworld")
                                && at.x() == source.getPosition().x
                                && at.y() == source.getPosition().y
                                && at.z() == source.getPosition().z
                                && at.yaw() == source.getRotation().y
                                && at.pitch() == source.getRotation().x,
                        "position of " + request);
                require(
                        helper,
                        texts(answer).equals(List.of("alpha", "beta")),
                        "texts of '" + line[0] + "': " + texts(answer));
                require(
                        helper,
                        answer.getRange().getStart() == line[0].lastIndexOf(' ') + 1
                                && answer.getRange().getEnd() == line[0].length(),
                        "range of '" + line[0] + "': " + answer.getRange());
            }

            // The real packet handler answers the client with the same range and texts.
            mock.channel().outboundMessages().clear();
            mock.player()
                    .connection
                    .handleCustomCommandSuggestions(
                            new ServerboundCommandSuggestionPacket(42, "/eriscmpl one tw"));
            Suggestions sent = null;
            for (Object packet : mock.channel().outboundMessages()) {
                if (packet instanceof ClientboundCommandSuggestionsPacket suggestions
                        && suggestions.id() == 42) {
                    sent = suggestions.toSuggestions();
                }
            }
            require(helper, sent != null, "no suggestion packet was sent");
            require(
                    helper,
                    texts(sent).equals(List.of("alpha", "beta"))
                            && sent.getRange().getStart() == "/eriscmpl one ".length()
                            && sent.getRange().getEnd() == "/eriscmpl one tw".length(),
                    "packet: " + sent);
        } finally {
            registration.close();
            bridge.close();
            remove(helper, mock);
        }
        helper.succeed();
    }

    /** The client asks the server only for a node marked ask_server, as the command tree says. */
    @GameTest(template = "empty")
    public static void theArgsNodeOfTheClientTreeAsksTheServer(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        Subscription plain =
                bridge.commands()
                        .register("eriscmpltree", List.of("cp:eriscmpltree"), new Recording("a"));
        // Shadows a vanilla command: the overlay node is a converted copy of the built one.
        Subscription overlay =
                bridge.commands().register("seed", List.of("cp:seed"), new Recording("a"));
        try {
            mock.channel().outboundMessages().clear();
            // Seed needs a permission level, the plugin node that shadows it does not.
            server(helper).getCommands().sendCommands(mock.player());
            RootCommandNode<SharedSuggestionProvider> tree = null;
            for (Object packet : mock.channel().outboundMessages()) {
                if (packet instanceof ClientboundCommandsPacket commands) {
                    tree =
                            commands.getRoot(
                                    CommandBuildContext.simple(
                                            server(helper).registryAccess(),
                                            server(helper).getWorldData().enabledFeatures()));
                }
            }
            require(helper, tree != null, "no command tree was sent");
            for (String label : List.of("eriscmpltree", "cp:eriscmpltree", "seed", "cp:seed")) {
                CommandNode<SharedSuggestionProvider> node = tree.getChild(label);
                require(helper, node != null, "no /" + label + " in the client tree");
                require(
                        helper,
                        node.getChild("args") instanceof ArgumentCommandNode<?, ?> args
                                && args.getCustomSuggestions() != null
                                && SuggestionProviders.getName(
                                                castProvider(args.getCustomSuggestions()))
                                        .equals(
                                                ResourceLocation.withDefaultNamespace(
                                                        "ask_server")),
                        "the args node of /" + label + " does not ask the server");
            }
        } finally {
            overlay.close();
            plain.close();
            bridge.close();
            remove(helper, mock);
        }
        helper.succeed();
    }

    @SuppressWarnings("unchecked")
    private static com.mojang.brigadier.suggestion.SuggestionProvider<SharedSuggestionProvider>
            castProvider(com.mojang.brigadier.suggestion.SuggestionProvider<?> provider) {
        return (com.mojang.brigadier.suggestion.SuggestionProvider<SharedSuggestionProvider>)
                provider;
    }

    @GameTest(template = "empty")
    @SuppressWarnings("try")
    public static void aRefusedSourceNeverReachesTheCompleter(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        Recording hidden = new Recording(false, request -> List.of("a"));
        Recording denied = new Recording("a");
        Subscription first =
                bridge.commands().register("eriscmplhidden", List.of("cp:eriscmplhidden"), hidden);
        Subscription second =
                bridge.commands().register("eriscmpldenied", List.of("cp:eriscmpldenied"), denied);
        try {
            CommandSourceStack source = op(mock);
            require(
                    helper,
                    texts(complete(dispatcher(helper), source, "/eriscmplhidden ")).isEmpty()
                            && hidden.requests.isEmpty(),
                    "a command testPermissionSilent refuses was completed");
            require(
                    helper,
                    texts(complete(dispatcher(helper), source, "/eriscmpldenied ")).size() == 1,
                    "no completion before the deny");
            denied.requests.clear();
            String node = null;
            for (ParsedCommandNode<CommandSourceStack> parsed :
                    parse(dispatcher(helper), source, "/eriscmpldenied x")
                            .getContext()
                            .getNodes()) {
                if (node == null && parsed.getNode() instanceof ErisNode eris) {
                    node = eris.permissionNode();
                }
            }
            require(helper, node != null, "the command has no permission node");
            String refused = node;
            try (Subscription deny =
                    ErisPermissions.get()
                            .addProvider((subject, asked) ->
                                    asked.equals(refused) ? Tri.FALSE : Tri.UNDEFINED)) {
                require(
                        helper,
                        texts(complete(dispatcher(helper), source, "/eriscmpldenied ")).isEmpty()
                                && denied.requests.isEmpty(),
                        "a command a provider denies was completed");
            }
        } finally {
            second.close();
            first.close();
            bridge.close();
            remove(helper, mock);
        }
        helper.succeed();
    }

    /**
     * Completion follows the command that would run (ADR-023), in the live dispatcher and in the
     * one a reload builds.
     */
    @GameTest(template = "empty")
    public static void completionFollowsTheOwnerOfTheLabel(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        Recording vanilla = new Recording("pluginword");
        Recording mod = new Recording("pluginword");
        Subscription first =
                bridge.commands().register("gamemode", List.of("cpg:gamemode"), vanilla);
        Subscription second =
                bridge.commands().register("eristestmod", List.of("cpm:eristestmod"), mod);
        try {
            CommandSourceStack source = op(mock);
            checkOwners(helper, dispatcher(helper), source, vanilla, mod, "creative");

            ErisCommandDispatcher fresh = new ErisCommandDispatcher();
            fresh.register(
                    Commands.literal("gamemode")
                            .then(
                                    Commands.argument(
                                                    "mode",
                                                    com.mojang.brigadier.arguments
                                                            .StringArgumentType.word())
                                            .suggests((context, builder) ->
                                                    builder.suggest("stock").buildFuture())));
            ErisCommandDispatcher.sealVanilla(fresh);
            NeoForge.EVENT_BUS.post(
                    new RegisterCommandsEvent(
                            fresh,
                            Commands.CommandSelection.DEDICATED,
                            CommandBuildContext.simple(
                                    server(helper).registryAccess(),
                                    server(helper).getWorldData().enabledFeatures())));
            bridge.applyCommandOverlays(fresh);
            vanilla.requests.clear();
            mod.requests.clear();
            checkOwners(helper, fresh, source, vanilla, mod, "stock");
        } finally {
            second.close();
            first.close();
            bridge.close();
            remove(helper, mock);
        }
        helper.succeed();
    }

    private static void checkOwners(
            GameTestHelper helper,
            CommandDispatcher<CommandSourceStack> dispatcher,
            CommandSourceStack source,
            Recording vanilla,
            Recording mod,
            String stockWord) {
        require(
                helper,
                texts(complete(dispatcher, source, "/gamemode ")).equals(List.of("pluginword"))
                        && vanilla.requests.size() == 1,
                "the shadowed label did not ask the plugin: "
                        + texts(complete(dispatcher, source, "/gamemode ")));
        vanilla.requests.clear();
        List<String> stock = texts(complete(dispatcher, source, "/minecraft:gamemode "));
        require(
                helper,
                stock.contains(stockWord) && !stock.contains("pluginword"),
                "/minecraft:gamemode did not complete as vanilla: " + stock);
        require(helper, vanilla.requests.isEmpty(), "the plugin was asked for vanilla");
        List<String> owned = texts(complete(dispatcher, source, "/eristestmod "));
        require(
                helper,
                !owned.contains("pluginword") && mod.requests.isEmpty(),
                "a mod label asked the plugin: " + owned);
        require(
                helper,
                texts(complete(dispatcher, source, "/cpm:eristestmod "))
                                .equals(List.of("pluginword"))
                        && mod.requests.size() == 1,
                "plugin:label of a mod label did not ask the plugin");
        mod.requests.clear();
    }

    @GameTest(template = "empty")
    public static void anUnregisteredOrFailingCompleterAnswersNothing(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        Recording gone = new Recording("a");
        Recording throwing =
                new Recording(
                        true,
                        request -> {
                            if (request.arguments().equals("error")) {
                                throw new AssertionError("test error");
                            }
                            throw new IllegalStateException("test exception");
                        });
        Subscription first =
                bridge.commands().register("eriscmplgone", List.of("cp:eriscmplgone"), gone);
        Subscription second =
                bridge.commands().register("eriscmplthrow", List.of("cp:eriscmplthrow"), throwing);
        try {
            CommandSourceStack source = op(mock);
            require(
                    helper,
                    texts(complete(dispatcher(helper), source, "/eriscmplthrow x")).isEmpty()
                            && texts(complete(dispatcher(helper), source, "/eriscmplthrow error"))
                                    .isEmpty()
                            && throwing.requests.size() == 2,
                    "a failing completer did not give an empty answer");
            // Parsed while registered, asked after: the provider looks the label up itself.
            ParseResults<CommandSourceStack> parsed =
                    parse(dispatcher(helper), source, "/eriscmplgone ");
            first.close();
            CompletableFuture<Suggestions> future =
                    dispatcher(helper).getCompletionSuggestions(parsed);
            require(
                    helper,
                    future.isDone() && future.join().getList().isEmpty() && gone.requests.isEmpty(),
                    "an unregistered label was completed");
        } finally {
            second.close();
            first.close();
            bridge.close();
            remove(helper, mock);
        }
        helper.succeed();
    }

    /** The console and off-thread mods: the handler runs on the server thread all the same. */
    // Asked in a later tick: the synchronous tests of the batch all run in the first one, and when
    // they take longer than the completion timeout the request is answered empty before the server
    // thread gets to it.
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void aRequestFromAnotherThreadRunsOnTheServerThread(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Mock mock = mock(helper);
        Recording handler = new Recording("a");
        Subscription registration =
                bridge.commands().register("eriscmplasync", List.of("cp:eriscmplasync"), handler);
        AtomicReference<CompletableFuture<Suggestions>> answer = new AtomicReference<>();
        Thread serverThread = Thread.currentThread();
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(() -> {
                    ParseResults<CommandSourceStack> parsed =
                            parse(dispatcher(helper), op(mock), "/eriscmplasync ");
                    CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
                    Thread asker =
                            new Thread(
                                    () -> answer.set(dispatcher.getCompletionSuggestions(parsed)),
                                    "eris-test-completion");
                    asker.start();
                    try {
                        asker.join();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(e);
                    }
                    require(
                            helper,
                            handler.requests.isEmpty(),
                            "the handler ran off the server thread");
                })
                .thenWaitUntil(() -> {
                    if (!answer.get().isDone()) {
                        throw new GameTestAssertException("still waiting for the server thread");
                    }
                })
                .thenExecute(() -> {
                    require(
                            helper,
                            texts(answer.get().join()).equals(List.of("a"))
                                    && handler.threads.equals(List.of(serverThread)),
                            "answer " + texts(answer.get().join()) + " on " + handler.threads);
                    registration.close();
                    bridge.close();
                    remove(helper, mock);
                })
                .thenSucceed();
    }
}
