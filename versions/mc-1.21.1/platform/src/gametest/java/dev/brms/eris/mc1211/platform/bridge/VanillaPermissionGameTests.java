// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.CommandNode;
import dev.brms.eris.api.permission.ErisPermissions;
import dev.brms.eris.bridge.PermissionDefault;
import dev.brms.eris.bridge.PermissionNodeSpec;
import dev.brms.eris.bridge.PermissionsBridge;
import dev.brms.eris.bridge.ProviderKind;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.command.ErisCommandDispatcher;
import dev.brms.eris.mc1211.platform.command.ErisRootNode;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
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
 * commands follow Paper's defaults; without it they follow the game. The tests stand for the Paper
 * binding by registering the PLUGIN-owned nodes it declares and take them out again. Each test is
 * one synchronous body on the server thread, so no other test sees the rule.
 */
@SuppressWarnings("try") // providers are scoped by try-with-resources and never read
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class VanillaPermissionGameTests {

    private VanillaPermissionGameTests() {}

    private static final String PREFIX = "minecraft.command.";

    /** The commands everybody may use on Paper. */
    private static final Set<String> EVERYONE = Set.of("help", "me", "msg", "teammsg", "trigger");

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

    /** Declares Paper's tree for every vanilla root command; closing takes it out again. */
    private static Subscription paperTree(GameTestHelper helper) {
        List<String> names = new ArrayList<>();
        declare(names, "minecraft.command", PermissionDefault.OP);
        for (String label : root(helper).vanillaLabels()) {
            if (label.equals(root(helper).redirectTarget(label))) {
                declare(
                        names,
                        PREFIX + label,
                        EVERYONE.contains(label) ? PermissionDefault.TRUE : PermissionDefault.OP);
            }
        }
        return () -> names.forEach(permissions()::unregisterNode);
    }

    private static void declare(List<String> names, String name, PermissionDefault value) {
        permissions().registerNode(new PermissionNodeSpec(name, "", value, ProviderKind.PLUGIN));
        names.add(name);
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
        try (Subscription tree = paperTree(helper)) {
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
            try (Subscription tree = paperTree(helper)) {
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
        try (Subscription tree = paperTree(helper)) {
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
        try (Subscription tree = paperTree(helper)) {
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
        try (Subscription tree = paperTree(helper);
                Subscription command =
                        bridge.commands()
                                .register(
                                        "random",
                                        List.of("eristest:random"),
                                        (sender, label, args) -> true)) {
            require(helper, root(helper).overlay().containsKey("minecraft:random"), "no overlay");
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
        try (Subscription tree = paperTree(helper)) {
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
        try (Subscription tree = paperTree(helper)) {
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
        try (Subscription tree = paperTree(helper)) {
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

    // ---- rule off -------------------------------------------------------------------------

    @GameTest(template = "empty")
    public static void aModProviderAloneKeepsTheGameRule(GameTestHelper helper) {
        ServerPlayer player = player(helper, 0);
        ServerPlayer operator = player(helper, 2);
        try (Subscription mod =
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
