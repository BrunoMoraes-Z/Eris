// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.CommandNode;
import dev.brms.eris.api.permission.ErisPermissions;
import dev.brms.eris.bridge.PermissionDefault;
import dev.brms.eris.bridge.PermissionsBridge;
import dev.brms.eris.bridge.ProviderKind;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.command.ErisCommandDispatcher;
import dev.brms.eris.mc1211.platform.command.ErisLiteralNode;
import dev.brms.eris.mc1211.platform.command.ErisRootNode;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.functions.CommandFunction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * ADR-014 Amendment F on the live server: with Paper's permission tree in the bridge, vanilla
 * commands follow Paper's defaults; without it they follow the game. A real plugin binding may have
 * declared that tree already, so every test sets the state it needs through {@link VanillaRule}.
 * Each test is one synchronous body on the server thread, so no other test sees it.
 */
@SuppressWarnings("try") // providers are scoped by try-with-resources and never read
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class VanillaPermissionGameTests {

    private VanillaPermissionGameTests() {}

    private static final String PREFIX = "minecraft.command.";

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static CommandDispatcher<CommandSourceStack> dispatcher(GameTestHelper helper) {
        return server(helper).getCommands().getDispatcher();
    }

    private static ErisRootNode root(GameTestHelper helper) {
        return (ErisRootNode) dispatcher(helper).getRoot();
    }

    private static PermissionsBridge permissions() {
        return PermissionService.permissions();
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    /** A real player in the player list; an operator of {@code opLevel} when above zero. */
    private static ServerPlayer player(GameTestHelper helper, int opLevel) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-v-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        server(helper),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        if (opLevel > 0) {
            server(helper)
                    .getPlayerList()
                    .getOps()
                    .add(new ServerOpListEntry(cookie.gameProfile(), opLevel, false));
        }
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server(helper).getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    private static void remove(GameTestHelper helper, ServerPlayer player) {
        server(helper).getPlayerList().getOps().remove(player.getGameProfile());
        server(helper).getPlayerList().remove(player);
    }

    private static boolean usable(
            CommandDispatcher<CommandSourceStack> dispatcher,
            CommandSourceStack source,
            String input) {
        var parsed = dispatcher.parse(input, source);
        return parsed.getExceptions().isEmpty()
                && !parsed.getReader().canRead()
                && parsed.getContext().getLastChild().getCommand() != null;
    }

    private static boolean usable(GameTestHelper helper, CommandSourceStack source, String input) {
        return usable(dispatcher(helper), source, input);
    }

    /** The vanilla root labels the client tree of {@code source} would hold. */
    private static Set<String> shown(GameTestHelper helper, CommandSourceStack source) {
        Set<String> shown = new TreeSet<>();
        for (CommandNode<CommandSourceStack> child : root(helper).getChildren()) {
            if (root(helper).vanillaLabels().contains(child.getName()) && child.canUse(source)) {
                shown.add(child.getName());
            }
        }
        return shown;
    }

    private static CommandSourceStack nullSource(
            GameTestHelper helper, int level, ServerPlayer entity) {
        return new CommandSourceStack(
                CommandSource.NULL,
                Vec3.ZERO,
                Vec2.ZERO,
                helper.getLevel(),
                level,
                "sign",
                Component.literal("sign"),
                server(helper),
                entity);
    }

    // ---- rule on --------------------------------------------------------------------------

    @GameTest(template = "empty")
    public static void aNonOperatorLosesListAndRandomAndKeepsTheFive(GameTestHelper helper) {
        ServerPlayer player = player(helper, 0);
        try (VanillaRule rule = VanillaRule.on(helper)) {
            CommandSourceStack source = player.createCommandSourceStack();
            for (String input : List.of("list", "random value 1..5", "random roll 1..5")) {
                require(helper, !usable(helper, source, input), "parsed: " + input);
                boolean refused = false;
                try {
                    dispatcher(helper).execute(input, source);
                } catch (CommandSyntaxException expected) {
                    refused = true;
                }
                require(helper, refused, "executed: " + input);
            }
            Set<String> expected =
                    new TreeSet<>(
                            List.of("help", "me", "msg", "tell", "w", "teammsg", "tm", "trigger"));
            require(
                    helper,
                    shown(helper, source).equals(expected),
                    "client tree: " + shown(helper, source));
            require(helper, usable(helper, source, "me waves"), "me");
            require(helper, usable(helper, source, "tell Dev hi"), "tell");
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void everyOperatorLevelGetsEveryVanillaCommand(GameTestHelper helper) {
        for (int level = 1; level <= 3; level++) {
            ServerPlayer player = player(helper, level);
            try (VanillaRule rule = VanillaRule.on(helper)) {
                CommandSourceStack source = player.createCommandSourceStack();
                require(helper, !source.hasPermission(level + 1), "the level is " + level);
                for (String input :
                        List.of(
                                "stop",
                                "op Dev",
                                "list",
                                "random reset *",
                                "random value 1..5 foo:bar",
                                "debug function foo:bar",
                                "tp 0 0 0")) {
                    require(helper, usable(helper, source, input), level + ": " + input);
                }
                require(
                        helper,
                        shown(helper, source).contains("save-all")
                                && shown(helper, source).contains("xp"),
                        level + " client tree: " + shown(helper, source));
            } finally {
                remove(helper, player);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void anExplicitAnswerOnEitherNameComesFirst(GameTestHelper helper) {
        ServerPlayer player = player(helper, 0);
        ServerPlayer operator = player(helper, 2);
        try (VanillaRule rule = VanillaRule.on(helper)) {
            CommandSourceStack source = player.createCommandSourceStack();
            CommandSourceStack op = operator.createCommandSourceStack();
            for (String name : List.of("command.list", PREFIX + "list")) {
                try (Subscription grant = answer(name, Tri.TRUE)) {
                    require(helper, usable(helper, source, "list"), "granted by " + name);
                    require(
                            helper,
                            permissions().check(player.getUUID(), PREFIX + "list") == Tri.TRUE,
                            "query with " + name);
                }
                try (Subscription deny = answer(name, Tri.FALSE)) {
                    require(helper, !usable(helper, op, "list"), "denied by " + name);
                    require(
                            helper,
                            permissions().check(operator.getUUID(), PREFIX + "list") == Tri.FALSE,
                            "query denied with " + name);
                }
            }
            // The two names disagree: the query says what the gate does.
            try (Subscription a = answer("command.list", Tri.TRUE);
                    Subscription b = answer(PREFIX + "list", Tri.FALSE)) {
                require(helper, usable(helper, source, "list"), "command.list wins the gate");
                require(
                        helper,
                        permissions().check(player.getUUID(), PREFIX + "list") == Tri.TRUE,
                        "and the query");
            }
        } finally {
            remove(helper, player);
            remove(helper, operator);
        }
        helper.succeed();
    }

    private static Subscription answer(String node, Tri value) {
        return permissions()
                .addProvider(
                        ProviderKind.PLUGIN,
                        (subject, asked) -> asked.equals(node) ? value : Tri.UNDEFINED);
    }

    @GameTest(template = "empty")
    public static void theQueryEqualsTheGateForEveryVanillaRoot(GameTestHelper helper) {
        ServerPlayer player = player(helper, 0);
        ServerPlayer operator = player(helper, 2);
        try (VanillaRule rule = VanillaRule.on(helper)) {
            for (ServerPlayer subject : List.of(player, operator)) {
                CommandSourceStack source = subject.createCommandSourceStack();
                for (String label : root(helper).vanillaLabels()) {
                    boolean gate = root(helper).rawChild(label).canUse(source);
                    boolean query =
                            permissions().check(subject.getUUID(), PREFIX + label) == Tri.TRUE;
                    require(helper, gate == query, label + " gate=" + gate + " query=" + query);
                }
            }
        } finally {
            remove(helper, player);
            remove(helper, operator);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theNamespacedLabelOverAShadowedCommandFollowsTheRule(GameTestHelper helper) {
        ErisGameBridge bridge = new ErisGameBridge(server(helper), System.getLogger("eris-test"));
        ServerPlayer player = player(helper, 0);
        ServerPlayer operator = player(helper, 1);
        try (VanillaRule rule = VanillaRule.on(helper);
                Subscription command =
                        bridge.commands()
                                .register(
                                        "random",
                                        List.of("eristest:random"),
                                        (sender, label, args) -> true)) {
            require(
                    helper,
                    root(helper).overlay().get("minecraft:random") instanceof ErisLiteralNode alias
                            && alias.bare(),
                    "no overlay, or the alias lost the bare flag");
            require(
                    helper,
                    !usable(
                            helper,
                            player.createCommandSourceStack(),
                            "minecraft:random value 1..5"),
                    "non-operator");
            require(
                    helper,
                    usable(helper, operator.createCommandSourceStack(), "minecraft:random reset *"),
                    "operator");
            require(
                    helper,
                    usable(helper, player.createCommandSourceStack(), "random anything"),
                    "the plugin command is untouched");
        } finally {
            remove(helper, player);
            remove(helper, operator);
            bridge.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void onlyAPlayerTypingForItselfIsAffected(GameTestHelper helper) {
        ServerPlayer player = player(helper, 0);
        ServerPlayer fake =
                FakePlayerFactory.get(
                        helper.getLevel(), new GameProfile(UUID.randomUUID(), "eris-v-fake"));
        try (VanillaRule rule = VanillaRule.on(helper)) {
            // A sign: the player is the entity, not the source.
            require(helper, usable(helper, nullSource(helper, 2, player), "list"), "sign");
            require(helper, !usable(helper, nullSource(helper, 2, player), "stop"), "sign stop");
            // A source a mod raised keeps the game's rule, both ways.
            CommandSourceStack elevated = player.createCommandSourceStack().withPermission(2);
            require(helper, usable(helper, elevated, "list"), "elevated list");
            require(helper, !usable(helper, elevated, "stop"), "elevated stop");
            require(helper, usable(helper, fake.createCommandSourceStack(), "list"), "fake");
            // Command block and function level, and the console.
            require(helper, usable(helper, nullSource(helper, 2, null), "list"), "level 2");
            require(
                    helper,
                    usable(helper, server(helper).createCommandSourceStack(), "stop"),
                    "console");
            functionWithAMacro(helper);
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    /** A macro is parsed when it is instantiated, with the source the function was loaded with. */
    private static void functionWithAMacro(GameTestHelper helper) {
        CompoundTag arguments = new CompoundTag();
        arguments.putInt("max", 5);
        try {
            CommandFunction.fromLines(
                            ResourceLocation.fromNamespaceAndPath("eris", "vanilla_macro"),
                            dispatcher(helper),
                            nullSource(helper, 2, null),
                            List.of("list", "$random value 1..$(max)"))
                    .instantiate(arguments, dispatcher(helper));
        } catch (Exception e) {
            helper.fail("The function did not load: " + e);
        }
    }

    @GameTest(template = "empty")
    public static void aModCommandAndAModExtendedLabelKeepTheirRequirement(GameTestHelper helper) {
        ServerPlayer operator = player(helper, 1);
        ServerPlayer player = player(helper, 0);
        try (VanillaRule rule = VanillaRule.on(helper)) {
            require(
                    helper,
                    !usable(helper, operator.createCommandSourceStack(), "eristestmod"),
                    "a level-2 mod command stays closed for level 1");
            // A tree of its own, built as a reload builds one: "list" and "teleport" are vanilla's
            // until a mod adds to them.
            ErisCommandDispatcher own = new ErisCommandDispatcher();
            own.register(Commands.literal("list").executes(c -> 1));
            own.register(Commands.literal("random").executes(c -> 1));
            own.register(
                    Commands.literal("teleport")
                            .requires(s -> s.hasPermission(2))
                            .executes(c -> 1));
            own.register(
                    Commands.literal("tp")
                            .requires(s -> s.hasPermission(2))
                            .redirect(own.getRoot().getChild("teleport")));
            own.getRoot().seal();
            own.register(Commands.literal("list").then(Commands.literal("extra").executes(c -> 1)));
            own.register(
                    Commands.literal("teleport").then(Commands.literal("extra").executes(c -> 1)));
            CommandSourceStack source = player.createCommandSourceStack();
            require(helper, usable(own, source, "list extra"), "the mod's subcommand stays open");
            require(helper, usable(own, source, "list"), "the extended label is the mod's");
            require(helper, !usable(own, source, "random"), "an untouched one follows the rule");
            CommandSourceStack op = operator.createCommandSourceStack();
            require(
                    helper,
                    !own.getRoot().getChild("teleport").canUse(op),
                    "extended teleport keeps level 2");
            require(helper, !own.getRoot().getChild("tp").canUse(op), "and so does its alias");
        } finally {
            remove(helper, operator);
            remove(helper, player);
        }
        helper.succeed();
    }

    /** A reload builds a new Commands, and with it a new tree; the rule follows it. */
    @GameTest(template = "empty")
    public static void theTreeAReloadBuildsFollowsTheRule(GameTestHelper helper) {
        ServerPlayer operator = player(helper, 1);
        ServerPlayer player = player(helper, 0);
        try (VanillaRule rule = VanillaRule.on(helper)) {
            CommandDispatcher<CommandSourceStack> reloaded =
                    new Commands(
                                    Commands.CommandSelection.DEDICATED,
                                    CommandBuildContext.simple(
                                            server(helper).registryAccess(),
                                            server(helper).getWorldData().enabledFeatures()))
                            .getDispatcher();
            require(helper, reloaded.getRoot() != root(helper), "not a new tree");
            require(
                    helper,
                    !usable(reloaded, player.createCommandSourceStack(), "list"),
                    "non-operator list");
            require(
                    helper,
                    usable(reloaded, operator.createCommandSourceStack(), "stop"),
                    "level 1 stop");
            require(
                    helper,
                    !usable(reloaded, operator.createCommandSourceStack(), "eristestmod"),
                    "the mod command keeps level 2");
        } finally {
            remove(helper, operator);
            remove(helper, player);
        }
        helper.succeed();
    }

    // ---- what a mod adds ------------------------------------------------------------------

    /** A tree of its own, with four commands of vanilla's before the seal and a mod's after. */
    private static ErisCommandDispatcher moddedTree() {
        ErisCommandDispatcher own = new ErisCommandDispatcher();
        own.register(Commands.literal("list").executes(c -> 1));
        own.register(Commands.literal("time").requires(s -> s.hasPermission(2)).executes(c -> 1));
        own.register(Commands.literal("stop").requires(s -> s.hasPermission(4)).executes(c -> 1));
        own.register(Commands.literal("ban").requires(s -> s.hasPermission(3)).executes(c -> 1));
        // As a mod that opened vanilla's command to everybody would leave it.
        own.register(Commands.literal("seed").requires(s -> true).executes(c -> 1));
        own.getRoot().seal();
        own.register(Commands.literal("List").executes(c -> 1));
        own.register(Commands.literal("Stop").requires(s -> s.hasPermission(2)).executes(c -> 1));
        own.register(
                Commands.literal("time.foo").requires(s -> s.hasPermission(2)).executes(c -> 1));
        return own;
    }

    @GameTest(template = "empty")
    public static void aModRootThatLooksLikeAVanillaOneKeepsItsRequirement(GameTestHelper helper) {
        ServerPlayer operator = player(helper, 1);
        ServerPlayer player = player(helper, 0);
        try (VanillaRule rule = VanillaRule.on(helper)) {
            ErisCommandDispatcher own = moddedTree();
            CommandSourceStack source = player.createCommandSourceStack();
            CommandSourceStack op = operator.createCommandSourceStack();
            require(helper, usable(own, source, "List"), "non-operator loses /List");
            require(helper, !usable(own, op, "Stop"), "level 1 gains /Stop");
            require(helper, !usable(own, op, "time.foo"), "level 1 gains /time.foo");
            require(helper, usable(own, op, "stop"), "vanilla stop follows the rule");

            // A child under a mod's root does not make vanilla's command the mod's.
            own.register(Commands.literal("Stop").then(Commands.literal("a").executes(c -> 1)));
            own.register(Commands.literal("time.foo").then(Commands.literal("a").executes(c -> 1)));
            for (String label : List.of("stop", "time")) {
                require(
                        helper,
                        own.getRoot().ownerOf(label) == ErisRootNode.Owner.VANILLA,
                        label + " was taken for extended");
            }
        } finally {
            remove(helper, operator);
            remove(helper, player);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aVanillaCommandAModOpenedStaysOpenInGateAndQuery(GameTestHelper helper) {
        ServerPlayer player = player(helper, 0);
        try (VanillaRule rule = VanillaRule.on(helper)) {
            ErisCommandDispatcher own = moddedTree();
            require(helper, usable(own, player.createCommandSourceStack(), "seed"), "gate");
            McPermissions permissions = (McPermissions) permissions();
            Tri seed =
                    permissions.paperNameAnswer(player.getUUID(), PREFIX + "seed", own.getRoot());
            require(helper, seed == Tri.TRUE, "query of the opened command: " + seed);
            Tri ban = permissions.paperNameAnswer(player.getUUID(), PREFIX + "ban", own.getRoot());
            require(helper, ban == Tri.FALSE, "query of a closed command: " + ban);
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    /**
     * Guards the identity check of the bare flag on the live tree: only the commands registered
     * without a requirement carry it.
     */
    @GameTest(template = "empty")
    public static void theBareVanillaRootsAreTheSevenOfTheTable(GameTestHelper helper) {
        Set<String> bare = new TreeSet<>();
        for (String label : root(helper).vanillaLabels()) {
            if (root(helper).rawChild(label) instanceof ErisLiteralNode node && node.bare()) {
                bare.add(label);
            }
        }
        // Registered by the game only in a development run; a server has no /test.
        bare.remove("test");
        Set<String> expected =
                new TreeSet<>(
                        List.of(
                                "help", "list", "me", "msg", "tell", "w", "random", "teammsg", "tm",
                                "trigger"));
        require(helper, bare.equals(expected), "bare vanilla roots: " + bare);
        helper.succeed();
    }

    /** With the stock dispatcher the rule is off and the query reads the stock gate. */
    @GameTest(template = "empty")
    public static void theStockDispatcherKeepsTheGameRuleAndItsQuery(GameTestHelper helper) {
        ServerPlayer player = player(helper, 0);
        // The property is restored before the rule puts the specs back: it decides the flag.
        try (VanillaRule rule = VanillaRule.off(helper)) {
            stockGate(helper, player);
        } finally {
            remove(helper, player);
        }
        helper.succeed();
    }

    private static void stockGate(GameTestHelper helper, ServerPlayer player) {
        String previous = System.getProperty(ErisCommandDispatcher.KILL_SWITCH);
        try {
            System.setProperty(ErisCommandDispatcher.KILL_SWITCH, "false");
            VanillaRule.declare("minecraft.command", PermissionDefault.OP);
            VanillaRule.declare(PREFIX + "list", PermissionDefault.OP);
            VanillaRule.declare(PREFIX + "stop", PermissionDefault.OP);
            require(helper, !PermissionService.paperDefaults(), "the rule is on");

            CommandDispatcher<CommandSourceStack> stock = new CommandDispatcher<>();
            stock.register(Commands.literal("list").executes(c -> 1));
            stock.register(
                    Commands.literal("stop").requires(s -> s.hasPermission(4)).executes(c -> 1));
            McPermissions permissions = (McPermissions) permissions();
            Tri list =
                    permissions.stockNameAnswer(player.getUUID(), PREFIX + "list", stock.getRoot());
            Tri stop =
                    permissions.stockNameAnswer(player.getUUID(), PREFIX + "stop", stock.getRoot());
            require(
                    helper,
                    list == Tri.TRUE && stop == Tri.FALSE,
                    "list " + list + " stop " + stop);
        } finally {
            if (previous == null) {
                System.clearProperty(ErisCommandDispatcher.KILL_SWITCH);
            } else {
                System.setProperty(ErisCommandDispatcher.KILL_SWITCH, previous);
            }
        }
    }

    // ---- rule off -------------------------------------------------------------------------

    @GameTest(template = "empty")
    public static void aModProviderAloneKeepsTheGameRule(GameTestHelper helper) {
        ServerPlayer player = player(helper, 0);
        ServerPlayer operator = player(helper, 2);
        try (VanillaRule rule = VanillaRule.off(helper);
                Subscription mod =
                        ErisPermissions.get().addProvider((subject, asked) -> Tri.UNDEFINED)) {
            CommandSourceStack source = player.createCommandSourceStack();
            require(helper, usable(helper, source, "list"), "list");
            require(helper, usable(helper, source, "random value 1..5"), "random");
            require(
                    helper,
                    !usable(helper, operator.createCommandSourceStack(), "stop"),
                    "stop needs level 4");
            require(
                    helper,
                    permissions().check(player.getUUID(), PREFIX + "list") == Tri.TRUE,
                    "query");
        } finally {
            remove(helper, player);
            remove(helper, operator);
        }
        helper.succeed();
    }

    /**
     * Guards the table of ADR-014 F.3: the vanilla commands without a requirement are these seven
     * and their aliases. A version change that adds one needs a decision.
     */
    @GameTest(template = "empty")
    public static void theCommandsWithoutARequirementAreTheSevenOfTheTable(GameTestHelper helper) {
        Set<String> expected =
                new TreeSet<>(
                        List.of(
                                "help", "list", "me", "msg", "tell", "w", "random", "teammsg", "tm",
                                "trigger"));
        Set<String> shown = shown(helper, nullSource(helper, 0, null));
        // Registered by the game only in a development run; a server has no /test.
        shown.remove("test");
        require(helper, shown.equals(expected), "level 0 vanilla commands: " + shown);
        helper.succeed();
    }
}
