// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import dev.brms.eris.api.permission.ErisPermissions;
import dev.brms.eris.bridge.PermissionNodeSpec;
import dev.brms.eris.bridge.PermissionsBridge;
import dev.brms.eris.bridge.ProviderKind;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.mc1211.platform.bridge.PermissionService;
import dev.brms.eris.mc1211.platform.command.CommandNodes;
import dev.brms.eris.mc1211.platform.command.CommandTreeResender;
import dev.brms.eris.mc1211.platform.command.ErisArgumentNode;
import dev.brms.eris.mc1211.platform.command.ErisCommandDispatcher;
import dev.brms.eris.mc1211.platform.command.ErisLiteralNode;
import dev.brms.eris.mc1211.platform.command.ErisNode;
import dev.brms.eris.mc1211.platform.command.ErisRootNode;
import dev.brms.eris.mc1211.platform.command.OriginRegistry;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.server.command.CommandHelper;
import net.neoforged.neoforge.server.permission.PermissionAPI;
import net.neoforged.neoforge.server.permission.nodes.PermissionNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * In-game tests of the command nodes (ADR-014, Amendment A.8.6 cases a to l). They check behaviour,
 * not only that the Mixin was recorded: a Mixin on a class that fails to transform is skipped
 * silently, so "the dispatcher is ours" is asserted on the live server.
 */
@SuppressWarnings("try") // providers are scoped by try-with-resources and never read
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CommandNodeGameTests {

    private static final Logger LOGGER = LoggerFactory.getLogger("eris-test");

    private CommandNodeGameTests() {}

    // ---- helpers ---------------------------------------------------------------------------

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static CommandDispatcher<CommandSourceStack> dispatcher(GameTestHelper helper) {
        return server(helper).getCommands().getDispatcher();
    }

    /**
     * A player that is not in the player list, so tests do not disturb the ones that look players
     * up by name.
     */
    private static ServerPlayer mockPlayer(GameTestHelper helper) {
        return UnlistedPlayers.create(helper, UUID.randomUUID(), "eris-test-player");
    }

    /** A fake player: the command tree answers it as the game does at level 0. */
    private static ServerPlayer machine(GameTestHelper helper) {
        return FakePlayerFactory.get(
                helper.getLevel(), new GameProfile(UUID.randomUUID(), "eris-test-machine"));
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static Subscription provider(String node, Tri answer) {
        return ErisPermissions.get()
                .addProvider((subject, asked) -> asked.equals(node) ? answer : Tri.UNDEFINED);
    }

    /** A source of {@code player} with the given vanilla permission level. */
    private static CommandSourceStack source(ServerPlayer player, int level) {
        return player.createCommandSourceStack().withPermission(level);
    }

    /** Whether the whole input parses to an executable command for this source. */
    private static boolean usable(
            CommandDispatcher<CommandSourceStack> dispatcher,
            CommandSourceStack source,
            String input) {
        ParseResults<CommandSourceStack> parsed = dispatcher.parse(input, source);
        return parsed.getExceptions().isEmpty()
                && !parsed.getReader().canRead()
                && parsed.getContext().getLastChild().getCommand() != null;
    }

    private static List<String> suggestions(
            CommandDispatcher<CommandSourceStack> dispatcher,
            CommandSourceStack source,
            String input)
            throws InterruptedException, ExecutionException {
        List<String> texts = new ArrayList<>();
        for (Suggestion suggestion :
                dispatcher
                        .getCompletionSuggestions(dispatcher.parse(input, source))
                        .get()
                        .getList()) {
            texts.add(suggestion.getText());
        }
        return texts;
    }

    /** The client tree exactly as {@code Commands.sendCommands} builds it. */
    @SuppressWarnings("unchecked")
    private static RootCommandNode<SharedSuggestionProvider> clientTree(
            CommandDispatcher<CommandSourceStack> dispatcher, CommandSourceStack source) {
        RootCommandNode<SharedSuggestionProvider> result = new RootCommandNode<>();
        CommandHelper.mergeCommandNode(
                dispatcher.getRoot(),
                result,
                new HashMap<>(),
                source,
                context -> 0,
                suggestion ->
                        (SuggestionProvider<SharedSuggestionProvider>)
                                (SuggestionProvider<?>) suggestion);
        return result;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> literal(String name) {
        return LiteralArgumentBuilder.literal(name);
    }

    // ---- (a) and (b): the substitution is live ----------------------------------------------

    /**
     * (a) The Mixin applied and the live dispatcher is the Eris one; (b) vanilla nodes converted.
     */
    @GameTest(template = "empty")
    public static void dispatcherIsSubstituted(GameTestHelper helper) {
        require(
                helper,
                MixinAudit.isApplied("CommandsMixin"),
                "CommandsMixin not recorded: " + MixinAudit.describe());
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        require(
                helper,
                dispatcher instanceof ErisCommandDispatcher,
                "Commands.getDispatcher() is a " + dispatcher.getClass().getName());
        CommandNode<CommandSourceStack> gamemode = dispatcher.getRoot().getChild("gamemode");
        require(helper, gamemode instanceof ErisLiteralNode, "the vanilla gamemode node");
        require(
                helper,
                ((ErisNode) gamemode).permissionNode().equals("command.gamemode"),
                "the permission node of gamemode");
        require(
                helper,
                gamemode.getChild("gamemode") instanceof ErisArgumentNode<?>,
                "the argument below gamemode");
        helper.succeed();
    }

    // ---- (c) grant, (d) deny ----------------------------------------------------------------

    /**
     * (c) A provider grants a vanilla command to a non-op in parse, execution, suggestions, tree.
     */
    @GameTest(template = "empty")
    public static void providerGrantsAVanillaCommand(GameTestHelper helper)
            throws CommandSyntaxException, InterruptedException, ExecutionException {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        ServerPlayer player = mockPlayer(helper);
        CommandSourceStack source = source(player, 0);
        require(helper, !usable(dispatcher, source, "gamemode survival"), "stock denies a non-op");
        require(helper, clientTree(dispatcher, source).getChild("gamemode") == null, "stock tree");
        try (Subscription ignored = provider("command.gamemode", Tri.TRUE)) {
            require(helper, usable(dispatcher, source, "gamemode survival"), "parse is granted");
            require(
                    helper,
                    dispatcher.execute(dispatcher.parse("gamemode creative", source)) >= 0,
                    "execution is granted");
            require(
                    helper,
                    suggestions(dispatcher, source, "gamemode ").contains("survival"),
                    "suggestions follow the grant");
            require(
                    helper,
                    clientTree(dispatcher, source).getChild("gamemode") != null,
                    "the client tree shows the granted command");
        }
        require(
                helper,
                !usable(dispatcher, source, "gamemode survival"),
                "revoked with the provider");
        helper.succeed();
    }

    /** (d) An explicit FALSE denies an operator in parse and in the client tree. */
    @GameTest(template = "empty")
    public static void providerDeniesAnOperator(GameTestHelper helper) {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        ServerPlayer player = mockPlayer(helper);
        CommandSourceStack op = source(player, 4);
        require(helper, usable(dispatcher, op, "tp 0 0 0"), "stock allows an operator");
        require(helper, clientTree(dispatcher, op).getChild("tp") != null, "stock tree has tp");
        try (Subscription ignored = provider("command.tp", Tri.FALSE)) {
            require(helper, !usable(dispatcher, op, "tp 0 0 0"), "parse is denied");
            require(helper, clientTree(dispatcher, op).getChild("tp") == null, "the tree hides tp");
            require(
                    helper,
                    clientTree(dispatcher, op).getChild("gamemode") != null,
                    "other commands stay");
        }
        require(helper, usable(dispatcher, op, "tp 0 0 0"), "allowed again");
        helper.succeed();
    }

    /** Console, command blocks and functions have no player: they keep the stock requirement. */
    @GameTest(template = "empty")
    public static void nonPlayerSourcesKeepTheStockRequirement(GameTestHelper helper) {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        CommandSourceStack console = server(helper).createCommandSourceStack();
        try (Subscription ignored = provider("command.gamemode", Tri.FALSE)) {
            require(
                    helper,
                    dispatcher.getRoot().getChild("gamemode").canUse(console),
                    "the console is not a subject of the bridge");
        }
        helper.succeed();
    }

    // ---- (e) no provider equals stock, also after a reload ----------------------------------

    /**
     * (e) With no provider the tree and every {@code canUse} result equal the stock dispatcher's,
     * on a freshly built {@code Commands} (what {@code /reload} does), and the kill switch keeps
     * the stock class.
     */
    @GameTest(template = "empty")
    public static void noProviderEqualsStockAndSurvivesAReload(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        CommandBuildContext context =
                CommandBuildContext.simple(
                        server.registryAccess(), server.getWorldData().enabledFeatures());
        Commands eris = new Commands(Commands.CommandSelection.DEDICATED, context);
        require(
                helper,
                eris.getDispatcher() instanceof ErisCommandDispatcher,
                "the Mixin did not apply to a new Commands (reload)");
        String previous = System.getProperty(ErisCommandDispatcher.KILL_SWITCH);
        Commands stock;
        System.setProperty(ErisCommandDispatcher.KILL_SWITCH, "false");
        try {
            stock = new Commands(Commands.CommandSelection.DEDICATED, context);
        } finally {
            if (previous == null) {
                System.clearProperty(ErisCommandDispatcher.KILL_SWITCH);
            } else {
                System.setProperty(ErisCommandDispatcher.KILL_SWITCH, previous);
            }
        }
        require(
                helper,
                stock.getDispatcher().getClass() == CommandDispatcher.class
                        && stock.getDispatcher().getRoot().getClass() == RootCommandNode.class,
                "the kill switch keeps the stock dispatcher");
        ServerPlayer player = mockPlayer(helper);
        List<CommandSourceStack> sources =
                List.of(
                        // Level 0 is a mod machine: to a player who is no operator, Paper's
                        // rule closes commands the game leaves open (ADR-014 F.3).
                        source(machine(helper), 0),
                        source(player, 2),
                        source(player, 4),
                        server.createCommandSourceStack());
        int[] counted = new int[1];
        String difference =
                firstDifference(
                        eris.getDispatcher().getRoot(),
                        stock.getDispatcher().getRoot(),
                        "",
                        sources,
                        counted);
        require(helper, difference == null, "Eris tree differs from stock: " + difference);
        LOGGER.info("ERIS-CENSUS parity compared {} nodes", counted[0]);
        helper.succeed();
    }

    /**
     * A provider with no opinion about anything (what FTB Ranks answers for a command it has no
     * rank rule for) leaves every {@code canUse} equal to stock for operator levels 0, 2, 4 and the
     * console, although the provider layer is switched on.
     */
    @GameTest(template = "empty")
    public static void aProviderWithNoOpinionEqualsStock(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        CommandBuildContext context =
                CommandBuildContext.simple(
                        server.registryAccess(), server.getWorldData().enabledFeatures());
        try (Subscription ignored =
                ErisPermissions.get().addProvider((subject, node) -> Tri.UNDEFINED)) {
            require(helper, PermissionService.commandProviders(), "the layer is not switched on");
            Commands eris = new Commands(Commands.CommandSelection.DEDICATED, context);
            String previous = System.getProperty(ErisCommandDispatcher.KILL_SWITCH);
            Commands stock;
            System.setProperty(ErisCommandDispatcher.KILL_SWITCH, "false");
            try {
                stock = new Commands(Commands.CommandSelection.DEDICATED, context);
            } finally {
                if (previous == null) {
                    System.clearProperty(ErisCommandDispatcher.KILL_SWITCH);
                } else {
                    System.setProperty(ErisCommandDispatcher.KILL_SWITCH, previous);
                }
            }
            ServerPlayer player = mockPlayer(helper);
            List<CommandSourceStack> sources =
                    List.of(
                            // Level 0 is a mod machine: to a player who is no operator, Paper's
                            // rule closes commands the game leaves open (ADR-014 F.3).
                            source(machine(helper), 0),
                            source(player, 2),
                            source(player, 4),
                            server.createCommandSourceStack());
            String difference =
                    firstDifference(
                            eris.getDispatcher().getRoot(),
                            stock.getDispatcher().getRoot(),
                            "",
                            sources,
                            new int[1]);
            require(helper, difference == null, "no-opinion provider changed: " + difference);
        }
        helper.succeed();
    }

    /**
     * Plugin command nodes are MOD-owned. A plugin provider governs them too (ADR-014 Amendment
     * D.8); a mod provider decides where the plugin provider has no opinion.
     */
    @GameTest(template = "empty")
    public static void pluginProvidersGovernModOwnedCommandNodes(GameTestHelper helper) {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        PermissionsBridge permissions = PermissionService.permissions();
        require(
                helper,
                permissions
                        .node("command.hello")
                        .map(spec -> spec.owner() == ProviderKind.MOD)
                        .orElse(false),
                "command.hello is MOD-owned");
        CommandSourceStack nonOp = source(mockPlayer(helper), 0);
        require(helper, usable(dispatcher, nonOp, "hello"), "open without providers");
        try (Subscription mod = ErisPermissions.get().addProvider((s, n) -> Tri.UNDEFINED);
                Subscription plugin =
                        permissions.addProvider(
                                ProviderKind.PLUGIN,
                                (s, n) -> n.equals("command.hello") ? Tri.FALSE : Tri.UNDEFINED)) {
            require(helper, !usable(dispatcher, nonOp, "hello"), "the plugin provider denies");
            try (Subscription grant = provider("command.hello", Tri.TRUE)) {
                require(helper, !usable(dispatcher, nonOp, "hello"), "the plugin outranks the mod");
            }
        }
        try (Subscription mod = provider("command.hello", Tri.FALSE)) {
            require(
                    helper,
                    !usable(dispatcher, nonOp, "hello"),
                    "a silent plugin, the mod decides");
        }
        helper.succeed();
    }

    private static String firstDifference(
            CommandNode<CommandSourceStack> a,
            CommandNode<CommandSourceStack> b,
            String path,
            List<CommandSourceStack> sources,
            int[] counted) {
        Set<String> names = new HashSet<>();
        a.getChildren().forEach(child -> names.add(child.getName()));
        b.getChildren().forEach(child -> names.add(child.getName()));
        for (String name : names) {
            CommandNode<CommandSourceStack> x = a.getChild(name);
            CommandNode<CommandSourceStack> y = b.getChild(name);
            String here = path + "/" + name;
            if (x == null || y == null) {
                return here + " missing on one side";
            }
            counted[0]++;
            boolean redirectDiffers =
                    (x.getRedirect() == null) != (y.getRedirect() == null)
                            || x.getRedirect() != null
                                    && !x.getRedirect().getName().equals(y.getRedirect().getName());
            boolean typeDiffers =
                    x instanceof ArgumentCommandNode<?, ?> ax
                            && y instanceof ArgumentCommandNode<?, ?> ay
                            && ax.getType().getClass() != ay.getType().getClass();
            if ((x instanceof LiteralCommandNode) != (y instanceof LiteralCommandNode)
                    || (x.getCommand() == null) != (y.getCommand() == null)
                    || x.isFork() != y.isFork()
                    || redirectDiffers
                    || typeDiffers) {
                return here + " has another shape";
            }
            for (CommandSourceStack source : sources) {
                if (x.canUse(source) != y.canUse(source)) {
                    return here + " canUse differs";
                }
            }
            String nested = firstDifference(x, y, here, sources, counted);
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }

    // ---- (f) a mod command through RegisterCommandsEvent ------------------------------------

    /**
     * (f) A mod command with a permission-level requirement: granted to a non-op, denied to an op.
     */
    @GameTest(template = "empty")
    public static void modCommandThroughRegisterCommandsEvent(GameTestHelper helper) {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        ServerPlayer player = mockPlayer(helper);
        CommandSourceStack nonOp = source(player, 0);
        CommandSourceStack op = source(player, 4);
        require(
                helper,
                TestModCommands.returnedBy(dispatcher) != null
                        && TestModCommands.returnedBy(dispatcher)
                                == dispatcher.getRoot().getChild("eristestmod"),
                "the node returned by register is the node in the tree");
        require(helper, !usable(dispatcher, nonOp, "eristestmod"), "stock denies the non-op");
        require(helper, usable(dispatcher, op, "eristestmod"), "stock allows the op");
        try (Subscription ignored = provider("command.eristestmod", Tri.TRUE)) {
            require(helper, usable(dispatcher, nonOp, "eristestmod"), "granted to the non-op");
        }
        try (Subscription ignored = provider("command.eristestmod", Tri.FALSE)) {
            require(helper, !usable(dispatcher, op, "eristestmod"), "denied to the op");
        }
        helper.succeed();
    }

    // ---- (g) and (h): direct insertion at the root and at depth -----------------------------

    /** (g) {@code getRoot().addChild(stock)} converts the node and its stock child. */
    @GameTest(template = "empty")
    public static void directInsertionAtTheRootIsConverted(GameTestHelper helper)
            throws CommandSyntaxException, InterruptedException, ExecutionException {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        LiteralCommandNode<CommandSourceStack> stock =
                literal("eristestraw")
                        .requires(source -> source.hasPermission(2))
                        .executes(context -> 4)
                        .then(literal("child").executes(context -> 5))
                        .build();
        dispatcher.getRoot().addChild(stock);
        CommandNode<CommandSourceStack> top = dispatcher.getRoot().getChild("eristestraw");
        require(
                helper,
                top instanceof ErisLiteralNode && top != stock,
                "the top node is converted");
        CommandNode<CommandSourceStack> child = top.getChild("child");
        require(helper, child instanceof ErisLiteralNode, "the child is converted");
        require(
                helper,
                ((ErisNode) top).permissionNode().equals("command.eristestraw")
                        && ((ErisNode) child).permissionNode().equals("command.eristestraw.child"),
                "both levels resolve command.<path>");

        ServerPlayer player = mockPlayer(helper);
        CommandSourceStack nonOp = source(player, 0);
        CommandSourceStack op = source(player, 4);
        require(helper, !usable(dispatcher, nonOp, "eristestraw child"), "stock denies");
        try (Subscription ignored = provider("command.eristestraw", Tri.TRUE)) {
            require(helper, usable(dispatcher, nonOp, "eristestraw child"), "parse granted");
            require(
                    helper,
                    dispatcher.execute(dispatcher.parse("eristestraw child", nonOp)) == 5,
                    "execution granted");
            require(
                    helper,
                    suggestions(dispatcher, nonOp, "eristestraw ").contains("child"),
                    "suggestions granted");
            require(
                    helper,
                    clientTree(dispatcher, nonOp).getChild("eristestraw") != null,
                    "client tree granted");
        }
        try (Subscription ignored = provider("command.eristestraw.child", Tri.FALSE)) {
            require(helper, usable(dispatcher, op, "eristestraw"), "the parent stays usable");
            require(helper, !usable(dispatcher, op, "eristestraw child"), "the child is denied");
            require(
                    helper,
                    clientTree(dispatcher, op).getChild("eristestraw").getChild("child") == null,
                    "the client tree hides the denied child");
        }
        helper.succeed();
    }

    /** (h) {@code addChild} on an Eris node at depth converts a stock argument with its path. */
    @GameTest(template = "empty")
    public static void directInsertionAtDepthIsConverted(GameTestHelper helper) {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        dispatcher.register(literal("eristestdepth").executes(context -> 1));
        CommandNode<CommandSourceStack> top = dispatcher.getRoot().getChild("eristestdepth");
        ArgumentCommandNode<CommandSourceStack, Integer> argument =
                RequiredArgumentBuilder.<CommandSourceStack, Integer>argument(
                                "amount", IntegerArgumentType.integer())
                        .executes(context -> 6)
                        .build();
        top.addChild(argument);
        CommandNode<CommandSourceStack> inTree = top.getChild("amount");
        require(
                helper,
                inTree instanceof ErisArgumentNode<?> && inTree != argument,
                "the argument is converted");
        require(
                helper,
                ((ErisNode) inTree).permissionNode().equals("command.eristestdepth.amount"),
                "the path at depth");
        helper.succeed();
    }

    // ---- (i) same-name merge ---------------------------------------------------------------

    /**
     * (i) A merge keeps the existing instance and requirement and takes the command and children.
     */
    @GameTest(template = "empty")
    public static void sameNameMergeKeepsIdentity(GameTestHelper helper) {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        Command<CommandSourceStack> a = context -> 1;
        Command<CommandSourceStack> c = context -> 3;
        LiteralCommandNode<CommandSourceStack> first =
                dispatcher.register(literal("eristestmerge").requires(source -> true).executes(a));
        dispatcher
                .getRoot()
                .addChild(
                        literal("eristestmerge")
                                .requires(source -> false)
                                .then(literal("bar").executes(context -> 2))
                                .build());
        require(
                helper,
                dispatcher.getRoot().getChild("eristestmerge") == first,
                "the existing instance stays in the tree");
        require(helper, first.getCommand() == a, "the command stays A: the incoming had none");
        require(
                helper,
                first.getChild("bar") instanceof ErisLiteralNode
                        && ((ErisNode) first.getChild("bar"))
                                .permissionNode()
                                .equals("command.eristestmerge.bar"),
                "the merged child is converted");
        require(
                helper,
                first.canUse(server(helper).createCommandSourceStack()),
                "the first requirement wins");
        dispatcher.getRoot().addChild(literal("eristestmerge").executes(c).build());
        require(helper, first.getCommand() == c, "an incoming command replaces the old one");
        helper.succeed();
    }

    /**
     * (i2) A mod hangs the node {@code register} returned for a merged registration under its own
     * command (Occultism does this with {@code debug}). As in stock Brigadier that node is the
     * detached built node: it must not gain the children of the command it merged into, or the
     * mod's command grows nodes the official server does not have.
     */
    @GameTest(template = "empty")
    public static void mergedRegistrationReturnsTheDetachedNode(GameTestHelper helper) {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        dispatcher.register(literal("eristestdbg").then(literal("start").executes(context -> 1)));
        LiteralCommandNode<CommandSourceStack> returned =
                dispatcher.register(
                        literal("eristestdbg").then(literal("ai").executes(context -> 1)));
        dispatcher.register(literal("eristestocc").then(returned));
        CommandNode<CommandSourceStack> shared = dispatcher.getRoot().getChild("eristestdbg");
        CommandNode<CommandSourceStack> hung =
                dispatcher.getRoot().getChild("eristestocc").getChild("eristestdbg");
        require(helper, shared.getChild("start") != null, "the tree command keeps start");
        require(helper, shared.getChild("ai") != null, "the tree command took ai");
        require(helper, hung != null && hung.getChild("ai") != null, "the hung node has ai");
        require(helper, hung.getChild("start") == null, "the hung node has no start, as in stock");
        require(helper, hung != shared, "the hung node is not the tree command");
        require(
                helper,
                ((ErisNode) hung).permissionNode().equals("command.eristestocc.eristestdbg"),
                "the hung node is named by the path it hangs at");
        helper.succeed();
    }

    // ---- (j) plugin commands ----------------------------------------------------------------

    /** (j) A plugin command is an Eris node named command.label, and a provider decides it. */
    @GameTest(template = "empty")
    public static void pluginCommandHasACommandNode(GameTestHelper helper) {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        CommandNode<CommandSourceStack> hello = dispatcher.getRoot().getChild("hello");
        require(helper, hello instanceof ErisLiteralNode, "the hello plugin command");
        require(
                helper,
                ((ErisNode) hello).permissionNode().equals("command.hello"),
                "plugin commands get command.<label>");
        ServerPlayer player = mockPlayer(helper);
        CommandSourceStack nonOp = source(player, 0);
        require(helper, usable(dispatcher, nonOp, "hello"), "the plugin command is open");
        try (Subscription ignored = provider("command.hello", Tri.FALSE)) {
            require(helper, !usable(dispatcher, nonOp, "hello"), "a mod can deny a plugin command");
        }
        helper.succeed();
    }

    // ---- (k) origin sync -------------------------------------------------------------------

    /** (k) A late child of the stock original is reported before and converted by sync(). */
    @GameTest(template = "empty")
    public static void originSyncPicksUpLateChildren(GameTestHelper helper) {
        ErisRootNode root = (ErisRootNode) dispatcher(helper).getRoot();
        LiteralCommandNode<CommandSourceStack> original =
                literal("eristestsync").executes(context -> 1).build();
        root.addChild(original);
        original.addChild(literal("late").executes(context -> 2).build());
        require(helper, root.getChild("eristestsync").getChild("late") == null, "not seen yet");
        require(helper, root.origins().desyncs() >= 1, "the census reports the desync");
        root.origins().sync();
        require(
                helper,
                root.getChild("eristestsync").getChild("late") instanceof ErisLiteralNode,
                "sync converted the late child");
        require(helper, root.origins().desyncs() == 0, "no desync left");
        helper.succeed();
    }

    // ---- (l) redirects ---------------------------------------------------------------------

    /**
     * (l) Redirects into the tree map to the Eris target; one outside the tree is kept, counted.
     */
    @GameTest(template = "empty")
    public static void redirectsAreMapped(GameTestHelper helper) {
        ErisRootNode root = (ErisRootNode) dispatcher(helper).getRoot();
        CommandNode<CommandSourceStack> tp = root.getChild("tp");
        root.addChild(literal("eristestalias").redirect(tp).build());
        require(
                helper,
                root.getChild("eristestalias").getRedirect() == tp,
                "redirect to an Eris node");

        LiteralCommandNode<CommandSourceStack> original =
                literal("eristestredirtarget").executes(context -> 1).build();
        root.addChild(original);
        root.addChild(literal("eristestalias2").redirect(original).build());
        require(
                helper,
                root.getChild("eristestalias2").getRedirect()
                        == root.getChild("eristestredirtarget"),
                "redirect to an inserted original is mapped to its copy");

        int kept = root.origins().census().keptRedirects();
        LiteralCommandNode<CommandSourceStack> outside = literal("eristestoutside").build();
        root.addChild(literal("eristestalias3").redirect(outside).build());
        require(
                helper,
                root.getChild("eristestalias3").getRedirect() == outside
                        && root.origins().census().keptRedirects() == kept + 1,
                "redirect outside the tree is kept and counted");
        helper.succeed();
    }

    // ---- permission nodes, census, resend, cost ---------------------------------------------

    /** The command nodes are registered in the bridge registry and mirrored into PermissionAPI. */
    @GameTest(template = "empty")
    public static void commandNodesAreRegistered(GameTestHelper helper) {
        PermissionsBridge permissions = PermissionService.permissions();
        PermissionNodeSpec spec = permissions.node("command.gamemode").orElse(null);
        require(
                helper,
                spec != null && spec.owner() == ProviderKind.MOD,
                "command.gamemode is a MOD-owned node of the bridge");
        boolean mirrored = false;
        for (PermissionNode<?> node : PermissionAPI.getRegisteredNodes()) {
            if (node.getNodeName().equals("command.gamemode")) {
                mirrored = true;
            }
        }
        require(helper, mirrored, "command.gamemode is a PermissionAPI node");
        helper.succeed();
    }

    /** The census finds no stock node in the live tree; the numbers are logged for the report. */
    @GameTest(template = "empty")
    public static void censusFindsNoStockNode(GameTestHelper helper) {
        long start = System.nanoTime();
        OriginRegistry.Census census = CommandNodes.census(server(helper), true);
        long syncMicros = (System.nanoTime() - start) / 1000;
        require(helper, census != null, "the live dispatcher is not an Eris dispatcher");
        LOGGER.info(
                "ERIS-CENSUS live tree: {} (sync and census took {} microseconds)",
                CommandNodes.describe(census),
                syncMicros);
        require(
                helper,
                census.foreign() == 0,
                "stock nodes in the tree: " + census.foreignByClass());
        helper.succeed();
    }

    /** Requests from any thread are coalesced into one resend per player and tick. */
    @GameTest(template = "empty")
    public static void treeResendIsDebounced(GameTestHelper helper) throws InterruptedException {
        ServerPlayer player = mockPlayer(helper);
        List<UUID> sent = new ArrayList<>();
        CommandTreeResender resender =
                new CommandTreeResender(
                        server(helper),
                        () -> true,
                        id -> id.equals(player.getUUID()) ? player : null,
                        p -> sent.add(p.getUUID()));
        Thread other = new Thread(() -> resender.request(player.getUUID()));
        other.start();
        other.join();
        resender.request(player.getUUID());
        resender.request(player.getUUID());
        resender.request(UUID.randomUUID()); // not online: ignored
        require(helper, sent.isEmpty(), "nothing is sent before the flush");
        CommandTreeResender idle =
                new CommandTreeResender(
                        server(helper), () -> false, id -> player, p -> sent.add(null));
        idle.request(player.getUUID());
        helper.runAfterDelay(
                2,
                () -> {
                    require(helper, sent.equals(List.of(player.getUUID())), "sent: " + sent);
                    helper.succeed();
                });
    }

    /**
     * Cost of {@code canUse}: with no provider it is a few volatile reads and allocates nothing;
     * with a provider that has no opinion the numbers are logged. JMH cannot reach Minecraft
     * classes, so the benchmark is here.
     */
    @GameTest(template = "empty")
    public static void canUseCost(GameTestHelper helper) {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        CommandNode<CommandSourceStack> eris = dispatcher.getRoot().getChild("gamemode");
        CommandNode<CommandSourceStack> stock =
                literal("gamemode").requires(source -> source.hasPermission(2)).build();
        ServerPlayer player = mockPlayer(helper);
        CommandSourceStack source = source(player, 4);
        // With plugins loaded the Paper binding adds PLUGIN providers (attachments, services), so
        // the
        // layer is already on; this is the state every server with plugins is in.
        boolean layerOn = PermissionService.commandProviders();
        double[] none = measure(eris, source);
        double[] reference = measure(stock, source);
        double[] with;
        try (Subscription ignored = provider("command.other", Tri.TRUE)) {
            require(helper, PermissionService.commandProviders(), "the provider is not seen");
            with = measure(eris, source);
        }
        LOGGER.info(
                "ERIS-BENCH canUse ns/op and B/op (layer on at start: {}): stock requirement {} ns {} B, Eris baseline"
                        + " {} ns {} B, Eris with a provider without opinion {} ns {} B",
                layerOn,
                String.format("%.2f", reference[0]),
                String.format("%.3f", reference[1]),
                String.format("%.2f", none[0]),
                String.format("%.3f", none[1]),
                String.format("%.2f", with[0]),
                String.format("%.3f", with[1]));
        require(helper, none[1] < 0.01, "canUse allocates: " + none[1] + " B/op");
        require(
                helper,
                with[1] < 0.01,
                "canUse with a mod provider allocates: " + with[1] + " B/op");
        helper.succeed();
    }

    /** {nanoseconds per call, bytes per call} of {@code node.canUse(source)}. */
    private static double[] measure(
            CommandNode<CommandSourceStack> node, CommandSourceStack source) {
        com.sun.management.ThreadMXBean threads =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().threadId();
        int iterations = 3_000_000;
        boolean sink = false;
        for (int i = 0; i < iterations; i++) {
            sink ^= node.canUse(source);
        }
        long bytes = threads.getThreadAllocatedBytes(thread);
        long start = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            sink ^= node.canUse(source);
        }
        long elapsed = System.nanoTime() - start;
        bytes = threads.getThreadAllocatedBytes(thread) - bytes;
        if (sink && elapsed < 0) {
            throw new AssertionError(); // keeps the loop alive
        }
        return new double[] {(double) elapsed / iterations, (double) bytes / iterations};
    }
}
