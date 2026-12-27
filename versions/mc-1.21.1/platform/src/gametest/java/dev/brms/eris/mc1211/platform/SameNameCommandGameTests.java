// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import dev.brms.eris.api.permission.ErisPermissions;
import dev.brms.eris.bridge.CommandOwner;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.mc1211.platform.bridge.ErisGameBridge;
import dev.brms.eris.mc1211.platform.command.ErisCommandDispatcher;
import dev.brms.eris.mc1211.platform.command.ErisNode;
import dev.brms.eris.mc1211.platform.command.ErisRootNode;
import dev.brms.eris.meta.config.ErisConfigDefaults;
import dev.brms.eris.meta.config.ErisConfigFile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.server.command.CommandHelper;

/**
 * Same-name command policy on the live server (ADR-023): a plugin command wins against a vanilla
 * one and loses against a mod's, both switchable, the namespaced ways in stay, and unregistering
 * brings the shadowed command back. With a bridge every vanilla command also answers to {@code
 * minecraft:<label>} (amendment A). Every test is one synchronous body on the server thread, so the
 * tests of a batch cannot interleave on the shared dispatcher.
 */
@SuppressWarnings("try")
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SameNameCommandGameTests {

    private SameNameCommandGameTests() {}

    // ---- helpers ---------------------------------------------------------------------------

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static CommandDispatcher<CommandSourceStack> dispatcher(GameTestHelper helper) {
        return server(helper).getCommands().getDispatcher();
    }

    private static ErisRootNode root(GameTestHelper helper) {
        if (dispatcher(helper).getRoot() instanceof ErisRootNode root) {
            return root;
        }
        helper.fail("The live dispatcher is not an Eris dispatcher");
        throw new IllegalStateException();
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ServerPlayer player(GameTestHelper helper) {
        return UnlistedPlayers.create(helper, UUID.randomUUID(), "eris-same-name");
    }

    private static CommandSourceStack opSource(ServerPlayer player) {
        return player.createCommandSourceStack().withPermission(4);
    }

    /** A source that is not a player and records what is sent to it. */
    private static CommandSourceStack console(GameTestHelper helper, List<String> replies) {
        CommandSource capture =
                new CommandSource() {
                    @Override
                    public void sendSystemMessage(Component message) {
                        replies.add(message.getString());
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
                };
        return new CommandSourceStack(
                capture,
                Vec3.ZERO,
                Vec2.ZERO,
                helper.getLevel(),
                4,
                "eris-test",
                Component.literal("eris-test"),
                server(helper),
                null);
    }

    private static boolean usable(
            CommandDispatcher<CommandSourceStack> dispatcher,
            CommandSourceStack source,
            String input) {
        ParseResults<CommandSourceStack> parsed = dispatcher.parse(input, source);
        return parsed.getExceptions().isEmpty()
                && !parsed.getReader().canRead()
                && parsed.getContext().getLastChild().getCommand() != null;
    }

    /** The permission nodes of every Eris node the parse walked through, redirects included. */
    private static List<String> walkedNodes(
            CommandDispatcher<CommandSourceStack> dispatcher,
            CommandSourceStack source,
            String input) {
        List<String> nodes = new ArrayList<>();
        CommandContextBuilder<CommandSourceStack> context =
                dispatcher.parse(input, source).getContext();
        while (context != null) {
            context.getNodes()
                    .forEach(parsed -> {
                        if (parsed.getNode() instanceof ErisNode eris) {
                            nodes.add(eris.permissionNode());
                        }
                    });
            context = context.getChild();
        }
        return nodes;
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
                        (com.mojang.brigadier.suggestion.SuggestionProvider<
                                        SharedSuggestionProvider>)
                                (com.mojang.brigadier.suggestion.SuggestionProvider<?>) suggestion);
        return result;
    }

    private static Set<String> childNames(CommandNode<?> node) {
        Set<String> names = new HashSet<>();
        node.getChildren().forEach(child -> names.add(child.getName()));
        return names;
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        return new ErisGameBridge(server(helper), System.getLogger("eris-test"));
    }

    private static Path policyFile(GameTestHelper helper) {
        return server(helper).getServerDirectory().resolve(ErisConfigFile.FILE_NAME);
    }

    private static Subscription registerRecording(
            ErisGameBridge bridge, String name, String plugin, List<String> seen) {
        return bridge.commands()
                .register(
                        name,
                        List.of(plugin + ":" + name),
                        (sender, label, args) -> {
                            seen.add(label + "|" + String.join(" ", args));
                            return true;
                        });
    }

    // ---- origin ----------------------------------------------------------------------------

    /** The Mixin on the registration event seals exactly what Minecraft registered. */
    @GameTest(template = "empty")
    public static void vanillaLabelsAreSealedBeforeTheEvent(GameTestHelper helper) {
        require(
                helper,
                dev.brms.eris.mc1211.platform.MixinAudit.isApplied("CommandsMixin"),
                "CommandsMixin not recorded");
        ErisRootNode root = root(helper);
        for (String label :
                List.of("gamemode", "execute", "tp", "give", "xp", "clear", "enchant", "kill")) {
            require(
                    helper,
                    root.ownerOf(label) == ErisRootNode.Owner.VANILLA,
                    "/" + label + " should be vanilla, is " + root.ownerOf(label));
        }
        // Commands that mods and NeoForge register inside RegisterCommandsEvent are not vanilla.
        require(
                helper,
                root.ownerOf("eristestmod") == ErisRootNode.Owner.MOD,
                "the test mod's command is not a mod command: " + root.ownerOf("eristestmod"));
        require(
                helper,
                root.ownerOf("neoforge") == ErisRootNode.Owner.MOD,
                "NeoForge's own command is not a mod command: " + root.ownerOf("neoforge"));
        require(
                helper,
                !root.vanillaLabels().contains("eristestmod")
                        && !root.vanillaLabels().contains("neoforge"),
                "a mod label is in the vanilla set");
        helper.succeed();
    }

    // ---- plugin beats vanilla ---------------------------------------------------------------

    /**
     * The Paper case: {@code /gamemode} reaches the plugin, {@code /minecraft:gamemode} and the
     * plugin's own namespaced way in both work, the client tree and completion follow, and closing
     * the registration brings vanilla back untouched.
     */
    @GameTest(template = "empty")
    public static void pluginBeatsVanillaAndVanillaComesBack(GameTestHelper helper)
            throws CommandSyntaxException, InterruptedException, ExecutionException {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        ErisRootNode root = root(helper);
        ServerPlayer player = player(helper);
        CommandSourceStack op = opSource(player);
        CommandNode<CommandSourceStack> vanilla = root.rawChild("gamemode");
        // A test spanning ticks may hold a bridge: start from the plain tree and give its overlay
        // back at the end.
        Map<String, CommandNode<CommandSourceStack>> held = root.overlay();
        root.publishOverlay(Map.of());
        Set<String> treeBefore = childNames(clientTree(dispatcher, op));
        List<String> seen = new ArrayList<>();
        List<String> replies = new ArrayList<>();
        ErisGameBridge bridge = bridge(helper);
        Subscription registration = registerRecording(bridge, "gamemode", "essentialsa", seen);
        try {
            require(
                    helper,
                    dispatcher.getRoot().getChild("gamemode") != vanilla
                            && root.rawChild("gamemode") == vanilla,
                    "the plugin node did not shadow the vanilla node, or touched it");

            // The line a client sends reaches the plugin, with the arguments after the label.
            dispatcher.execute("gamemode creative", console(helper, replies));
            dispatcher.execute("essentialsa:gamemode survival", console(helper, replies));
            require(
                    helper,
                    seen.equals(List.of("gamemode|creative", "essentialsa:gamemode|survival")),
                    "the plugin did not receive the lines: " + seen);

            // The vanilla command is reachable under minecraft: and really runs.
            require(
                    helper,
                    usable(dispatcher, op, "minecraft:gamemode creative"),
                    "/minecraft:gamemode creative is not usable");
            require(
                    helper,
                    walkedNodes(dispatcher, op, "minecraft:gamemode creative")
                            .contains("command.gamemode.gamemode"),
                    "/minecraft:gamemode did not walk the vanilla subtree: "
                            + walkedNodes(dispatcher, op, "minecraft:gamemode creative"));
            dispatcher.execute("minecraft:gamemode creative", op);
            require(
                    helper,
                    player.gameMode.getGameModeForPlayer() == GameType.CREATIVE,
                    "vanilla gamemode did not run through /minecraft:gamemode");
            dispatcher.execute("minecraft:gamemode survival", op);
            require(
                    helper,
                    player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL,
                    "vanilla gamemode did not run a second time");
            require(helper, seen.size() == 2, "the vanilla way in reached the plugin: " + seen);

            // Completion of the label.
            require(
                    helper,
                    suggestions(dispatcher, op, "gam").contains("gamemode"),
                    "no completion for /gam: " + suggestions(dispatcher, op, "gam"));
            require(
                    helper,
                    suggestions(dispatcher, op, "minecraft:gam").contains("minecraft:gamemode"),
                    "no completion for /minecraft:gam");

            require(
                    helper,
                    suggestions(dispatcher, op, "minecraft:gamemode cr").contains("creative"),
                    "no completion behind minecraft:gamemode: "
                            + suggestions(dispatcher, op, "minecraft:gamemode cr"));

            // The permission node list still holds the shadowed vanilla subtree and the plugin's.
            Set<String> nodes = root.origins().permissionNodes();
            require(
                    helper,
                    nodes.contains("command.gamemode.gamemode")
                            && nodes.contains("command.essentialsa:gamemode")
                            && nodes.contains("command.gamemode"),
                    "permission nodes lost the shadowed subtree or the plugin node");

            // The tree sent to the client: the plugin's literal with a free-text argument in place
            // of vanilla's subcommands, plus the minecraft: way in.
            RootCommandNode<SharedSuggestionProvider> tree = clientTree(dispatcher, op);
            require(
                    helper,
                    tree.getChild("gamemode") != null
                            && childNames(tree.getChild("gamemode")).equals(Set.of("args")),
                    "client tree of /gamemode: "
                            + (tree.getChild("gamemode") == null
                                    ? "missing"
                                    : childNames(tree.getChild("gamemode"))));
            require(
                    helper,
                    tree.getChild("minecraft:gamemode") != null,
                    "client tree has no minecraft:gamemode");
            require(
                    helper,
                    tree.getChild("essentialsa:gamemode") != null,
                    "client tree has no essentialsa:gamemode");
            // The alias leads, through its redirect, to vanilla's subcommands.
            CommandNode<SharedSuggestionProvider> alias = tree.getChild("minecraft:gamemode");
            require(
                    helper,
                    alias.getRedirect() != null && alias.getRedirect().getChild("gamemode") != null,
                    "the client's minecraft:gamemode does not reach vanilla's argument: "
                            + alias.getRedirect());
        } finally {
            registration.close();
            bridge.close();
        }

        require(
                helper,
                dispatcher.getRoot().getChild("gamemode") == vanilla,
                "vanilla gamemode did not come back");
        require(
                helper,
                root.overlay().isEmpty(),
                "overlay left behind: " + root.overlay().keySet());
        require(
                helper,
                childNames(clientTree(dispatcher, op)).equals(treeBefore),
                "the client tree after unregistering differs from before: "
                        + childNames(clientTree(dispatcher, op)));
        require(
                helper,
                usable(dispatcher, op, "gamemode survival")
                        && !usable(dispatcher, op, "minecraft:gamemode survival"),
                "vanilla did not come back exactly (or the alias stayed)");
        seen.clear();
        dispatcher.execute("gamemode creative", op);
        require(
                helper,
                seen.isEmpty() && player.gameMode.getGameModeForPlayer() == GameType.CREATIVE,
                "vanilla did not run after the plugin was gone: " + seen);
        dispatcher.execute("gamemode survival", op);
        root.publishOverlay(held);
        helper.succeed();
    }

    /**
     * Permission identities (ADR-023): the plugin command is checked through the bridge with its
     * own node and the vanilla command, reached as {@code /minecraft:gamemode}, keeps its.
     */
    @GameTest(template = "empty")
    public static void overridingCommandAndVanillaHaveSeparatePermissionNodes(
            GameTestHelper helper) {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        ServerPlayer player = player(helper);
        CommandSourceStack op = opSource(player);
        ErisGameBridge bridge = bridge(helper);
        Subscription registration =
                registerRecording(bridge, "gamemode", "essentialsb", new ArrayList<>());
        try {
            require(
                    helper,
                    walkedNodes(dispatcher, op, "gamemode creative")
                            .equals(
                                    List.of(
                                            "command.essentialsb:gamemode",
                                            "command.essentialsb:gamemode.args")),
                    "plugin command nodes: " + walkedNodes(dispatcher, op, "gamemode creative"));
            try (Subscription denyPlugin = provider("command.essentialsb:gamemode", Tri.FALSE)) {
                require(
                        helper,
                        !usable(dispatcher, op, "gamemode creative"),
                        "the plugin command ignored a deny of its own node");
                require(
                        helper,
                        usable(dispatcher, op, "minecraft:gamemode creative"),
                        "denying the plugin's node denied vanilla too");
            }
            try (Subscription denyVanilla = provider("command.gamemode", Tri.FALSE)) {
                require(
                        helper,
                        !usable(dispatcher, op, "minecraft:gamemode creative"),
                        "/minecraft:gamemode ignored a deny of the vanilla node");
                require(
                        helper,
                        usable(dispatcher, op, "gamemode creative"),
                        "denying the vanilla node denied the plugin command");
            }
            require(
                    helper,
                    usable(dispatcher, op, "gamemode creative"),
                    "the plugin command is not usable without providers");
        } finally {
            registration.close();
            bridge.close();
        }
        helper.succeed();
    }

    /**
     * The overlay and the mod-owned node rule together (ADR-014 Amendment B and ADR-023): with a
     * plugin shadowing {@code /gamemode}, the {@code PermissionAPI} gather keeps the vanilla
     * subtree and registers the plugin node as a MOD-owned command node, {@code eris:bridge} still
     * answers a spark node for a plugin manager, a plugin provider answers the plugin's own node,
     * and a mod-owned vanilla node answers {@code /minecraft:gamemode}.
     */
    @GameTest(template = "empty")
    @SuppressWarnings("removal")
    public static void overlayAndModOwnedNodesWorkTogether(GameTestHelper helper) {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        ErisGameBridge bridge = bridge(helper);
        dev.brms.eris.bridge.PermissionsBridge permissions = bridge.permissions();
        ServerPlayer player = player(helper);
        // eris:bridge sends a fake player to the wrapped handler (ADR-014, Amendment E.4).
        ServerPlayer asked = helper.makeMockServerPlayerInLevel();
        CommandSourceStack nonOp = player.createCommandSourceStack().withPermission(0);
        Subscription registration =
                registerRecording(bridge, "gamemode", "essentialsh", new ArrayList<>());
        List<Subscription> grants = new ArrayList<>();
        try {
            // The gather event sees the overlay: vanilla subtree and plugin node both registered.
            net.neoforged.neoforge.server.permission.events.PermissionGatherEvent.Nodes nodes =
                    new net.neoforged.neoforge.server.permission.events.PermissionGatherEvent
                            .Nodes();
            net.neoforged.neoforge.server.permission.nodes.PermissionNode<Boolean> profiler =
                    new net.neoforged.neoforge.server.permission.nodes.PermissionNode<>(
                            "spark",
                            "profiler",
                            net.neoforged.neoforge.server.permission.nodes.PermissionTypes.BOOLEAN,
                            (p, uuid, context) -> p != null && p.hasPermissions(4));
            nodes.addNodes(profiler);
            NeoForge.EVENT_BUS.post(nodes);
            require(
                    helper,
                    permissions.node("command.gamemode.gamemode").isPresent()
                            && permissions.node("command.gamemode").isPresent(),
                    "the shadowed vanilla subtree is missing from the registry");
            require(
                    helper,
                    permissions
                            .node("command.essentialsh:gamemode")
                            .map(spec -> spec.owner() == dev.brms.eris.bridge.ProviderKind.MOD)
                            .orElse(false),
                    "the plugin node is not a MOD-owned command node like every other");
            net.neoforged.neoforge.server.permission.events.PermissionGatherEvent.Handler handlers =
                    new net.neoforged.neoforge.server.permission.events.PermissionGatherEvent
                            .Handler();
            NeoForge.EVENT_BUS.post(handlers);
            net.neoforged.neoforge.server.permission.handler.IPermissionHandler handler =
                    handlers.getAvailablePermissionHandlerFactories()
                            .get(
                                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                                            "eris", "bridge"))
                            .create(nodes.getNodes());

            // spark still answers for a plugin manager while the override is active.
            require(helper, !handler.getPermission(asked, profiler), "spark silent: default");
            grants.add(
                    permissions.addProvider(
                            dev.brms.eris.bridge.ProviderKind.PLUGIN,
                            (subject, node) ->
                                    node.equals("spark.profiler") ? Tri.TRUE : Tri.UNDEFINED));
            require(helper, handler.getPermission(asked, profiler), "spark grant lost");

            // The plugin's own node is asked of the plugin providers (not registered, so PLUGIN
            // order); the mod-owned vanilla node behind the alias is asked of the mod providers.
            require(
                    helper,
                    usable(dispatcher, nonOp, "gamemode creative"),
                    "the plugin command is not usable by default");
            require(
                    helper,
                    !usable(dispatcher, nonOp, "minecraft:gamemode creative"),
                    "vanilla gamemode usable by a non-op");
            grants.add(provider("command.essentialsh:gamemode", Tri.FALSE));
            grants.add(provider("command.gamemode", Tri.TRUE));
            require(
                    helper,
                    !usable(dispatcher, nonOp, "gamemode creative"),
                    "a deny of the plugin node did not apply");
            require(
                    helper,
                    usable(dispatcher, nonOp, "minecraft:gamemode creative"),
                    "a grant of command.gamemode did not reach the alias");
        } finally {
            grants.forEach(Subscription::close);
            registration.close();
            permissions.unregisterNode("spark.profiler");
            bridge.close();
            helper.getLevel().getServer().getPlayerList().remove(asked);
        }
        helper.succeed();
    }

    /** A handler that shows the command only to the player named {@code viewer}. */
    private static dev.brms.eris.bridge.CommandHandler visibleTo(String viewer, List<String> seen) {
        return new dev.brms.eris.bridge.CommandHandler() {
            @Override
            public boolean execute(
                    dev.brms.eris.bridge.CommandSenderBridge sender, String label, String[] args) {
                seen.add(label + "|" + String.join(" ", args));
                return true;
            }

            @Override
            public boolean testPermissionSilent(dev.brms.eris.bridge.CommandSenderBridge sender) {
                return sender.name().equals(viewer);
            }
        };
    }

    private static ServerPlayer named(GameTestHelper helper, String name) {
        return UnlistedPlayers.create(helper, UUID.nameUUIDFromBytes(name.getBytes()), name);
    }

    /**
     * The plugin's silent permission test decides who sees the command in the tree and who can
     * parse it, as Paper's {@code BukkitCommandNode} requirement does, for a shadowing node and a
     * plain one alike.
     */
    @GameTest(template = "empty")
    public static void pluginPermissionHidesTheCommandFromTheTree(GameTestHelper helper) {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        ServerPlayer op = named(helper, "eris-viewer");
        ServerPlayer other = named(helper, "eris-other");
        CommandSourceStack opSource = op.createCommandSourceStack().withPermission(4);
        CommandSourceStack otherSource = other.createCommandSourceStack().withPermission(4);
        List<String> seen = new ArrayList<>();
        ErisGameBridge bridge = bridge(helper);
        List<Subscription> registrations = new ArrayList<>();
        try {
            registrations.add(
                    bridge.commands()
                            .register(
                                    "gamemode",
                                    List.of("essentialsi:gamemode"),
                                    visibleTo("eris-viewer", seen)));
            registrations.add(
                    bridge.commands()
                            .register(
                                    "erisvisible",
                                    List.of("essentialsi:erisvisible"),
                                    visibleTo("eris-viewer", seen)));
            RootCommandNode<SharedSuggestionProvider> seenBy = clientTree(dispatcher, opSource);
            RootCommandNode<SharedSuggestionProvider> hiddenFrom =
                    clientTree(dispatcher, otherSource);
            for (String label : List.of("gamemode", "erisvisible")) {
                require(helper, seenBy.getChild(label) != null, "the viewer does not see " + label);
                require(
                        helper,
                        hiddenFrom.getChild(label) == null,
                        "another player sees /" + label);
            }
            require(
                    helper,
                    hiddenFrom.getChild("essentialsi:gamemode") == null
                            && seenBy.getChild("essentialsi:gamemode") != null,
                    "the namespaced way in ignores the plugin's test");
            require(
                    helper,
                    usable(dispatcher, opSource, "gamemode creative")
                            && !usable(dispatcher, otherSource, "gamemode creative"),
                    "parse ignores the plugin's test");
            // A sender that is not a player has a bridge wrapper too: no exception, just a no.
            require(
                    helper,
                    !usable(dispatcher, console(helper, new ArrayList<>()), "erisvisible x"),
                    "the console passed the plugin's test");
            // A provider grant still wins over the plugin's test.
            try (Subscription grant = provider("command.essentialsi:erisvisible", Tri.TRUE)) {
                require(
                        helper,
                        usable(dispatcher, otherSource, "essentialsi:erisvisible x"),
                        "a provider grant did not win over the plugin's test");
            }
        } finally {
            registrations.forEach(Subscription::close);
            bridge.close();
        }
        helper.succeed();
    }

    /** Two plugins with the same label: the first keeps it, as on Paper. */
    @GameTest(template = "empty")
    public static void theFirstPluginKeepsALabel(GameTestHelper helper)
            throws CommandSyntaxException {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        List<String> first = new ArrayList<>();
        List<String> second = new ArrayList<>();
        List<String> replies = new ArrayList<>();
        ErisGameBridge bridge = bridge(helper);
        Subscription one = registerRecording(bridge, "erisdup", "plugina", first);
        Subscription two = registerRecording(bridge, "erisdup", "pluginb", second);
        try {
            dispatcher.execute("erisdup x", console(helper, replies));
            dispatcher.execute("pluginb:erisdup y", console(helper, replies));
            require(
                    helper,
                    first.equals(List.of("erisdup|x"))
                            && second.equals(List.of("pluginb:erisdup|y")),
                    "first " + first + " second " + second);
            // The first plugin is disabled while the second stays enabled: as on Paper (javap:
            // Command#unregister only clears the command's own entries), the bare label is not
            // handed to the second plugin, which keeps its plugin:label.
            one.close();
            boolean bareLabelGone = false;
            try {
                dispatcher.execute("erisdup z", console(helper, replies));
            } catch (CommandSyntaxException expected) {
                bareLabelGone = true;
            }
            require(helper, bareLabelGone, "the bare label went to the second plugin");
            dispatcher.execute("pluginb:erisdup w", console(helper, replies));
            require(
                    helper,
                    second.equals(List.of("pluginb:erisdup|y", "pluginb:erisdup|w")),
                    "the second plugin lost its prefixed name: " + second);
        } finally {
            one.close();
            two.close();
            bridge.close();
        }
        helper.succeed();
    }

    private static Subscription provider(String node, Tri answer) {
        return ErisPermissions.get()
                .addProvider((subject, asked) -> asked.equals(node) ? answer : Tri.UNDEFINED);
    }

    /** A redirect (xp -> experience): the alias leads to the end of the chain, like Paper's. */
    @GameTest(template = "empty")
    public static void aRedirectedVanillaCommandKeepsItsFallback(GameTestHelper helper) {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        ServerPlayer player = player(helper);
        CommandSourceStack op = opSource(player);
        ErisGameBridge bridge = bridge(helper);
        Subscription registration =
                registerRecording(bridge, "xp", "essentialsc", new ArrayList<>());
        try {
            require(
                    helper,
                    usable(
                            dispatcher,
                            op,
                            "minecraft:xp add " + player.getGameProfile().getName() + " 1"),
                    "/minecraft:xp is not usable");
            require(
                    helper,
                    walkedNodes(dispatcher, op, "xp 1").contains("command.essentialsc:xp"),
                    "/xp is not the plugin command");
        } finally {
            registration.close();
            bridge.close();
        }
        require(
                helper,
                usable(dispatcher, op, "xp query " + player.getGameProfile().getName() + " points"),
                "vanilla /xp did not return");
        helper.succeed();
    }

    // ---- mod beats plugin -------------------------------------------------------------------

    /**
     * The default for a mod command: the mod keeps the name, the plugin keeps its namespaced one.
     */
    @GameTest(template = "empty")
    public static void modBeatsPluginByDefault(GameTestHelper helper)
            throws CommandSyntaxException {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        ErisRootNode root = root(helper);
        List<String> seen = new ArrayList<>();
        List<String> replies = new ArrayList<>();
        CommandNode<CommandSourceStack> modNode = root.rawChild("eristestmod");
        ErisGameBridge bridge = bridge(helper);
        Subscription registration = registerRecording(bridge, "eristestmod", "essentialsd", seen);
        try {
            require(helper, root.getChild("eristestmod") == modNode, "a mod command was shadowed");
            require(
                    helper,
                    dispatcher.execute("eristestmod", console(helper, replies)) == 7,
                    "the mod command did not run");
            dispatcher.execute("essentialsd:eristestmod x", console(helper, replies));
            require(
                    helper,
                    seen.equals(List.of("essentialsd:eristestmod|x")),
                    "the namespaced plugin command did not run, or the bare one did: " + seen);
            require(helper, root.getChild("eristestmod") == modNode, "the mod node changed");
        } finally {
            registration.close();
            bridge.close();
        }
        helper.succeed();
    }

    // ---- config switches --------------------------------------------------------------------

    /** {@code plugin-overrides-vanilla = false}: vanilla keeps its name. */
    @GameTest(template = "empty")
    public static void vanillaCanKeepItsNameByConfig(GameTestHelper helper) throws IOException {
        Path file = policyFile(helper);
        require(
                helper,
                ErisConfigFile.set(
                        file,
                        ErisConfigDefaults.COMMANDS,
                        "plugin-overrides-vanilla",
                        ErisConfigFile.Value.ofBoolean(false)),
                "eris.toml could not be written");
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        ErisRootNode root = root(helper);
        ServerPlayer player = player(helper);
        CommandSourceStack op = opSource(player);
        List<String> seen = new ArrayList<>();
        ErisGameBridge bridge = bridge(helper);
        Subscription registration = null;
        try {
            registration = registerRecording(bridge, "gamemode", "essentialse", seen);
            require(
                    helper,
                    root.getChild("gamemode") == root.rawChild("gamemode"),
                    "vanilla was shadowed against the config");
            require(
                    helper,
                    walkedNodes(dispatcher, op, "gamemode creative")
                            .contains("command.gamemode.gamemode"),
                    "/gamemode is not vanilla: "
                            + walkedNodes(dispatcher, op, "gamemode creative"));
            require(
                    helper,
                    usable(dispatcher, op, "essentialse:gamemode creative")
                            && walkedNodes(dispatcher, op, "essentialse:gamemode creative")
                                    .contains("command.essentialse:gamemode"),
                    "the namespaced plugin command is gone");
        } finally {
            if (registration != null) {
                registration.close();
            }
            bridge.close();
            ErisConfigFile.set(
                    file,
                    ErisConfigDefaults.COMMANDS,
                    "plugin-overrides-vanilla",
                    ErisConfigFile.Value.ofBoolean(ErisConfigDefaults.PLUGIN_OVERRIDES_VANILLA));
            ErisConfigFile.set(
                    file,
                    ErisConfigDefaults.COMMANDS,
                    "plugin-overrides-mod",
                    ErisConfigFile.Value.ofBoolean(ErisConfigDefaults.PLUGIN_OVERRIDES_MOD));
        }
        helper.succeed();
    }

    /**
     * {@code plugin-overrides-mod = true}: the plugin takes the name, the mod stays as mod:name.
     */
    @GameTest(template = "empty")
    public static void pluginCanBeatAModByConfig(GameTestHelper helper)
            throws IOException, CommandSyntaxException {
        Path file = policyFile(helper);
        require(
                helper,
                ErisConfigFile.set(
                        file,
                        ErisConfigDefaults.COMMANDS,
                        "plugin-overrides-mod",
                        ErisConfigFile.Value.ofBoolean(true)),
                "eris.toml could not be written");
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        ErisRootNode root = root(helper);
        CommandNode<CommandSourceStack> modNode = root.rawChild("eristestmod");
        List<String> seen = new ArrayList<>();
        List<String> replies = new ArrayList<>();
        ErisGameBridge bridge = bridge(helper);
        Subscription registration = null;
        try {
            registration = registerRecording(bridge, "eristestmod", "essentialsf", seen);
            dispatcher.execute("eristestmod now", console(helper, replies));
            require(
                    helper,
                    seen.equals(List.of("eristestmod|now")),
                    "the plugin did not win: " + seen);
            require(
                    helper,
                    dispatcher.execute("mod:eristestmod", console(helper, replies)) == 7,
                    "the mod command is not reachable as mod:eristestmod");
            registration.close();
            registration = null;
            require(
                    helper,
                    root.getChild("eristestmod") == modNode
                            && !root.overlay().containsKey("mod:eristestmod"),
                    "the mod command did not come back");
            require(
                    helper,
                    dispatcher.execute("eristestmod", console(helper, replies)) == 7,
                    "the mod command does not run after the plugin is gone");
        } finally {
            if (registration != null) {
                registration.close();
            }
            bridge.close();
            ErisConfigFile.set(
                    file,
                    ErisConfigDefaults.COMMANDS,
                    "plugin-overrides-vanilla",
                    ErisConfigFile.Value.ofBoolean(ErisConfigDefaults.PLUGIN_OVERRIDES_VANILLA));
            ErisConfigFile.set(
                    file,
                    ErisConfigDefaults.COMMANDS,
                    "plugin-overrides-mod",
                    ErisConfigFile.Value.ofBoolean(ErisConfigDefaults.PLUGIN_OVERRIDES_MOD));
        }
        helper.succeed();
    }

    // ---- minecraft: names (amendment A) ------------------------------------------------------

    /** With no plugin command at all, the console reaches vanilla by {@code minecraft:<label>}. */
    @GameTest(template = "empty")
    public static void theConsoleUsesMinecraftNamesWithoutAnyPluginCommand(GameTestHelper helper)
            throws CommandSyntaxException {
        MinecraftServer server = server(helper);
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        CommandSourceStack console = server.createCommandSourceStack().withSuppressedOutput();
        Difficulty before = server.getWorldData().getDifficulty();
        Difficulty target = before == Difficulty.PEACEFUL ? Difficulty.EASY : Difficulty.PEACEFUL;
        ErisGameBridge bridge = bridge(helper);
        try {
            dispatcher.execute("minecraft:difficulty " + target.getKey(), console);
            require(
                    helper,
                    server.getWorldData().getDifficulty() == target,
                    "minecraft:difficulty did not run");
            int speed = server.getGameRules().getInt(GameRules.RULE_RANDOMTICKING);
            require(
                    helper,
                    dispatcher.execute("minecraft:gamerule randomTickSpeed", console) == speed,
                    "minecraft:gamerule did not run");
            require(
                    helper,
                    usable(dispatcher, console, "minecraft:fill 0 0 0 1 1 1 minecraft:stone"),
                    "minecraft:fill does not parse");
            require(
                    helper,
                    usable(dispatcher, console, "minecraft:op eris_nobody"),
                    "minecraft:op does not parse");
        } finally {
            server.setDifficulty(before, true);
            bridge.close();
        }
        helper.succeed();
    }

    /** Every sealed label has its name, leading where the label leads. */
    @GameTest(template = "empty")
    public static void everyVanillaLabelHasAMinecraftName(GameTestHelper helper) {
        ErisRootNode root = root(helper);
        ErisGameBridge bridge = bridge(helper);
        try {
            require(helper, !root.vanillaLabels().isEmpty(), "nothing was sealed");
            for (String label : root.vanillaLabels()) {
                require(
                        helper,
                        // A name the registered tree holds is left to its owner.
                        root.rawChild("minecraft:" + label) != null
                                || hasMinecraftName(root, label),
                        "no minecraft:" + label + " or it leads elsewhere");
                require(
                        helper,
                        bridge.commands().rootLabels().contains("minecraft:" + label),
                        "rootLabels misses minecraft:" + label);
            }
            require(
                    helper,
                    root.getChild("minecraft:eristestmod") == null
                            && root.getChild("minecraft:neoforge") == null,
                    "a command of a mod got a minecraft: name");
        } finally {
            bridge.close();
        }
        helper.succeed();
    }

    private static boolean hasMinecraftName(ErisRootNode root, String label) {
        CommandNode<CommandSourceStack> alias = root.getChild("minecraft:" + label);
        CommandNode<CommandSourceStack> end = root.rawChild(label);
        while (end.getRedirect() != null) {
            end = end.getRedirect();
        }
        return alias != null && alias.getRedirect() == end;
    }

    /** {@code tp} is itself a redirect: its {@code minecraft:} name runs the teleport. */
    @GameTest(template = "empty")
    public static void aRedirectedMinecraftNameRuns(GameTestHelper helper)
            throws CommandSyntaxException {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        var sheep = helper.spawnWithNoFreeWill(EntityType.SHEEP, new BlockPos(1, 2, 1));
        Vec3 to = sheep.position().add(0, 1, 0);
        ErisGameBridge bridge = bridge(helper);
        try {
            dispatcher.execute(
                    // Fixed notation: tests sit far enough out for toString to use an exponent.
                    String.format(
                            Locale.ROOT,
                            "minecraft:tp %s %.3f %.3f %.3f",
                            sheep.getUUID(),
                            to.x,
                            to.y,
                            to.z),
                    server(helper).createCommandSourceStack().withSuppressedOutput());
            require(
                    helper,
                    sheep.position().distanceTo(to) < 0.01,
                    "minecraft:tp did not move the entity: " + sheep.position() + " vs " + to);
        } finally {
            sheep.discard();
            bridge.close();
        }
        helper.succeed();
    }

    /** The name carries the requirement of its command: no way around it for a non-operator. */
    @GameTest(template = "empty")
    public static void aMinecraftNameKeepsTheRequirement(GameTestHelper helper) {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        ServerPlayer player = player(helper);
        CommandSourceStack nonOp = player.createCommandSourceStack().withPermission(0);
        String line = "minecraft:fill 0 0 0 1 1 1 minecraft:stone";
        ErisGameBridge bridge = bridge(helper);
        try {
            require(helper, usable(dispatcher, opSource(player), line), "an operator cannot");
            require(helper, !usable(dispatcher, nonOp, line), "a non-operator can fill");
            require(
                    helper,
                    clientTree(dispatcher, nonOp).getChild("minecraft:fill") == null,
                    "a non-operator is sent minecraft:fill");
        } finally {
            bridge.close();
        }
        helper.succeed();
    }

    /** Closing the bridge leaves the tree as it was, with no plugin command ever registered. */
    @GameTest(template = "empty")
    public static void closingTheBridgeRemovesTheMinecraftNames(GameTestHelper helper) {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        ErisRootNode root = root(helper);
        CommandSourceStack op = opSource(player(helper));
        // A test spanning ticks may hold a bridge: start from the plain tree and give its overlay
        // back at the end.
        Map<String, CommandNode<CommandSourceStack>> held = root.overlay();
        root.publishOverlay(Map.of());
        List<CommandNode<CommandSourceStack>> before = List.copyOf(root.getChildren());
        Set<String> sentBefore = childNames(clientTree(dispatcher, op));
        ErisGameBridge bridge = bridge(helper);
        try {
            require(
                    helper,
                    clientTree(dispatcher, op).getChild("minecraft:fill") != null,
                    "the client is not sent minecraft:fill");
        } finally {
            bridge.close();
        }
        require(helper, root.overlay().isEmpty(), "overlay left: " + root.overlay().keySet());
        require(
                helper,
                List.copyOf(root.getChildren()).equals(before),
                "the tree differs from before the bridge");
        require(
                helper,
                childNames(clientTree(dispatcher, op)).equals(sentBefore)
                        && !usable(dispatcher, op, "minecraft:list"),
                "the client tree differs from before the bridge");
        root.publishOverlay(held);
        helper.succeed();
    }

    /**
     * A mod adds to a vanilla command: {@code minecraft:<label>} is then the mod's and reaches what
     * it added. {@code setidletimeout} is used by no other test; the extension cannot be undone.
     */
    @GameTest(template = "empty")
    public static void aMinecraftNameReachesWhatAModAdded(GameTestHelper helper)
            throws CommandSyntaxException {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        ErisRootNode root = root(helper);
        List<String> runs = new ArrayList<>();
        ErisGameBridge bridge = bridge(helper);
        try {
            dispatcher.register(
                    Commands.literal("setidletimeout")
                            .then(
                                    Commands.literal("erismodsub")
                                            .executes(c -> {
                                                runs.add("run");
                                                return 9;
                                            })));
            require(
                    helper,
                    dispatcher.execute(
                                    "minecraft:setidletimeout erismodsub",
                                    server(helper).createCommandSourceStack())
                            == 9,
                    "minecraft:setidletimeout did not reach the mod's subcommand");
            require(
                    helper,
                    bridge.commands().ownerOf("minecraft:setidletimeout") == CommandOwner.MOD
                            && bridge.commands().ownerOf("setidletimeout") == CommandOwner.MOD,
                    "the owner of minecraft:setidletimeout is "
                            + bridge.commands().ownerOf("minecraft:setidletimeout"));
            // As during a /reload: the dispatcher has no minecraft: name yet.
            Map<String, CommandNode<CommandSourceStack>> held = root.overlay();
            root.publishOverlay(Map.of());
            try {
                require(
                        helper,
                        bridge.commands()
                                        .dispatch(
                                                bridge.console(),
                                                "minecraft:setidletimeout erismodsub")
                                && runs.size() == 2,
                        "the mod-extended name did not dispatch without the overlay: " + runs);
            } finally {
                root.publishOverlay(held);
            }
        } finally {
            bridge.close();
        }
        helper.succeed();
    }

    /**
     * A new dispatcher after {@code /reload} has no {@code minecraft:} name while the functions
     * compile, and all of them when the reload is over, with no plugin command shadowing anything.
     */
    @GameTest(template = "empty")
    public static void theMinecraftNamesComeBackAfterAReload(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ErisCommandDispatcher fresh = new ErisCommandDispatcher();
        fresh.register(Commands.literal("list").executes(c -> 1));
        ErisCommandDispatcher.sealVanilla(fresh);
        ErisGameBridge bridge = bridge(helper);
        try {
            NeoForge.EVENT_BUS.post(
                    new RegisterCommandsEvent(
                            fresh,
                            Commands.CommandSelection.DEDICATED,
                            CommandBuildContext.simple(
                                    server.registryAccess(),
                                    server.getWorldData().enabledFeatures())));
            require(helper, fresh.getRoot().overlay().isEmpty(), "published during the event");

            bridge.applyCommandOverlays(fresh);

            require(
                    helper,
                    fresh.getRoot().overlay().keySet().equals(Set.of("minecraft:list"))
                            && hasMinecraftName(fresh.getRoot(), "list"),
                    "after the reload: " + fresh.getRoot().overlay().keySet());
        } finally {
            bridge.close();
        }
        require(helper, fresh.getRoot().overlay().isEmpty(), "close left the new tree overlaid");
        helper.succeed();
    }

    /** A provider's deny of the command gates its {@code minecraft:} name, shadowed or not. */
    @GameTest(template = "empty")
    public static void aDenyOfTheCommandGatesItsMinecraftName(GameTestHelper helper) {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        CommandSourceStack op = opSource(player(helper));
        ErisGameBridge bridge = bridge(helper);
        try {
            require(
                    helper,
                    usable(dispatcher, op, "minecraft:gamemode creative"),
                    "not usable without providers");
            try (Subscription deny = provider("command.gamemode", Tri.FALSE)) {
                require(
                        helper,
                        !usable(dispatcher, op, "minecraft:gamemode creative"),
                        "minecraft:gamemode ignored the deny of command.gamemode");
            }
            require(
                    helper,
                    !usable(
                            dispatcher,
                            player(helper).createCommandSourceStack().withPermission(0),
                            "minecraft:tp 0 0 0"),
                    "a non-operator can use minecraft:tp");
        } finally {
            bridge.close();
        }
        helper.succeed();
    }

    /**
     * A plugin that registers {@code minecraft:<label>} takes the name, and unregistering gives it
     * back to vanilla. The plugin's node stays in the live tree (Brigadier cannot remove it);
     * {@code banlist} is used by no other test.
     */
    @GameTest(template = "empty")
    public static void aPluginGivesAMinecraftNameBack(GameTestHelper helper)
            throws CommandSyntaxException {
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        CommandSourceStack console = server(helper).createCommandSourceStack();
        List<String> seen = new ArrayList<>();
        ErisGameBridge bridge = bridge(helper);
        try {
            for (int round = 1; round <= 2; round++) {
                Subscription registration =
                        registerRecording(bridge, "minecraft:banlist", "essentialsm", seen);
                try {
                    dispatcher.execute("minecraft:banlist", console.withSuppressedOutput());
                    require(
                            helper,
                            seen.size() == round
                                    && bridge.commands().ownerOf("minecraft:banlist")
                                            == CommandOwner.PLUGIN,
                            "the plugin does not have the name in round " + round + ": " + seen);
                } finally {
                    registration.close();
                }
                dispatcher.execute("minecraft:banlist", console.withSuppressedOutput());
                require(
                        helper,
                        seen.size() == round
                                && bridge.commands().ownerOf("minecraft:banlist")
                                        == CommandOwner.VANILLA,
                        "vanilla did not get the name back in round " + round + ": " + seen);
            }
        } finally {
            bridge.close();
        }
        helper.succeed();
    }

    /** A vanilla command a mod removed from the tree gets no name and breaks nothing. */
    @GameTest(template = "empty")
    public static void aRemovedVanillaCommandGetsNoMinecraftName(GameTestHelper helper) {
        ErisCommandDispatcher fresh = new ErisCommandDispatcher();
        fresh.register(Commands.literal("list").executes(c -> 1));
        fresh.register(Commands.literal("seed").executes(c -> 1));
        ErisCommandDispatcher.sealVanilla(fresh);
        fresh.getRoot().getChildren().removeIf(node -> node.getName().equals("list"));
        ErisGameBridge bridge = bridge(helper);
        try {
            bridge.applyCommandOverlays(fresh);
            require(
                    helper,
                    fresh.getRoot().overlay().keySet().equals(Set.of("minecraft:seed")),
                    "overlay: " + fresh.getRoot().overlay().keySet());
        } finally {
            bridge.close();
        }
        helper.succeed();
    }

    /**
     * A replaced dispatcher is not kept after a reload, even with a command that captures it, as
     * {@code /help} does, and a plugin node in its overlay.
     */
    @GameTest(template = "empty")
    public static void aReplacedDispatcherIsNotKept(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Subscription registration =
                registerRecording(bridge, "gamemode", "essentialsn", new ArrayList<>());
        try {
            WeakReference<ErisCommandDispatcher> old = replacedDispatcher(bridge);
            NeoForge.EVENT_BUS.post(new OnDatapackSyncEvent(server(helper).getPlayerList(), null));
            for (int attempt = 0; attempt < 50 && old.get() != null; attempt++) {
                System.gc();
            }
            require(helper, old.get() == null, "the replaced dispatcher is still reachable");
        } finally {
            registration.close();
            bridge.close();
        }
        helper.succeed();
    }

    /** A method of its own, so no local of the test keeps the dispatcher alive. */
    private static WeakReference<ErisCommandDispatcher> replacedDispatcher(ErisGameBridge bridge) {
        ErisCommandDispatcher old = new ErisCommandDispatcher();
        old.register(
                Commands.literal("help")
                        .executes(c -> old.getSmartUsage(old.getRoot(), c.getSource()).size()));
        old.register(Commands.literal("gamemode").executes(c -> 1));
        ErisCommandDispatcher.sealVanilla(old);
        bridge.applyCommandOverlays(old);
        return new WeakReference<>(old);
    }

    // ---- built-in commands of the Paper binding ----------------------------------------------

    /**
     * The real {@code /version} and {@code /plugins} of the binding, which this server has because
     * it runs the fixture plugins: a player who is no operator (named so that the NMS fixture
     * leaves its permissible alone) sees and runs them, {@code /reload} stays vanilla's, and a new
     * dispatcher ({@code /reload}) has them again.
     */
    @GameTest(template = "empty")
    public static void versionAndPluginsServeAPlayerWhoIsNoOperator(GameTestHelper helper)
            throws CommandSyntaxException {
        require(helper, PluginService.active(), "the GameTest server runs fixture plugins");
        MinecraftServer server = server(helper);
        CommandDispatcher<CommandSourceStack> dispatcher = dispatcher(helper);
        ErisRootNode root = root(helper);
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(new GameProfile(id, "GuestNoOp"), false);
        ServerPlayer player =
                new ServerPlayer(
                        server,
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        try {
            CommandSourceStack guest = player.createCommandSourceStack();
            require(helper, !guest.hasPermission(1), "the player is an operator");
            List<String> labels =
                    List.of(
                            "version",
                            "ver",
                            "about",
                            "plugins",
                            "pl",
                            "bukkit:version",
                            "bukkit:plugins");
            RootCommandNode<SharedSuggestionProvider> tree = clientTree(dispatcher, guest);
            for (String label : labels) {
                require(helper, tree.getChild(label) != null, "a guest does not see /" + label);
            }
            channel.outboundMessages().clear();
            dispatcher.execute("version", guest);
            dispatcher.execute("plugins", guest);
            // The LabelTaker fixture: a plugin.yml command "version", which the built-in keeps, and
            // a command it registers at run time as "pl", which that alias of /plugins goes to.
            dispatcher.execute("labeltaker:version", guest);
            dispatcher.execute("pl", guest);
            List<String> replies = new ArrayList<>();
            for (Object packet : channel.outboundMessages()) {
                if (packet instanceof ClientboundSystemChatPacket chat) {
                    replies.add(chat.content().getString());
                }
            }
            require(
                    helper,
                    replies.stream().anyMatch(r -> r.contains("This server is running"))
                            && replies.stream().anyMatch(r -> r.startsWith("Plugins (")),
                    "no answer from /version or /plugins: " + replies);
            require(
                    helper,
                    replies.contains("labeltaker version as labeltaker:version")
                            && replies.contains("labeltaker pl")
                            && replies.stream().noneMatch(r -> r.endsWith(" as version")),
                    "the LabelTaker fixture did not get exactly its own names: " + replies);

            require(
                    helper,
                    root.ownerOf("reload") == ErisRootNode.Owner.VANILLA
                            && dispatcher.getRoot().getChild("reload") == root.rawChild("reload")
                            && root.getChild("bukkit:reload") == null
                            && tree.getChild("reload") == null,
                    "/reload is not vanilla's");

            ErisCommandDispatcher fresh = new ErisCommandDispatcher();
            fresh.register(Commands.literal("reload").executes(c -> 1));
            ErisCommandDispatcher.sealVanilla(fresh);
            NeoForge.EVENT_BUS.post(
                    new RegisterCommandsEvent(
                            fresh,
                            Commands.CommandSelection.DEDICATED,
                            CommandBuildContext.simple(
                                    server.registryAccess(),
                                    server.getWorldData().enabledFeatures())));
            for (String label : labels) {
                require(
                        helper,
                        fresh.getRoot().getChild(label) != null,
                        "/" + label + " is missing in a new dispatcher");
            }
            require(
                    helper,
                    fresh.getRoot().ownerOf("reload") == ErisRootNode.Owner.VANILLA,
                    "/reload is not vanilla's in a new dispatcher");
        } finally {
            server.getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * The built-ins register bare names without a {@code plugin:label} twin, so {@code
     * plugin-overrides-mod} does not give such a registration a mod's name.
     */
    @GameTest(template = "empty")
    public static void aRegistrationWithoutANamespaceNeverTakesAModsName(GameTestHelper helper)
            throws IOException {
        Path file = policyFile(helper);
        require(
                helper,
                ErisConfigFile.set(
                        file,
                        ErisConfigDefaults.COMMANDS,
                        "plugin-overrides-mod",
                        ErisConfigFile.Value.ofBoolean(true)),
                "eris.toml could not be written");
        ErisRootNode root = root(helper);
        CommandNode<CommandSourceStack> modNode = root.rawChild("eristestmod");
        ErisGameBridge bridge = bridge(helper);
        Subscription registration = null;
        try {
            registration =
                    bridge.commands()
                            .register("eristestmod", List.of(), (sender, label, args) -> true);
            require(
                    helper,
                    root.getChild("eristestmod") == modNode
                            && !root.overlay().containsKey("eristestmod"),
                    "the registration took the mod's name");
        } finally {
            if (registration != null) {
                registration.close();
            }
            bridge.close();
            ErisConfigFile.set(
                    file,
                    ErisConfigDefaults.COMMANDS,
                    "plugin-overrides-mod",
                    ErisConfigFile.Value.ofBoolean(ErisConfigDefaults.PLUGIN_OVERRIDES_MOD));
        }
        helper.succeed();
    }

    // ---- reload -----------------------------------------------------------------------------

    /**
     * {@code /reload} builds a new dispatcher: it is sealed again and the event fires, but the
     * plugin command only shadows vanilla's when the reload is over, so a function compiled during
     * the reload binds to the vanilla node, as the functions of a booting server do.
     */
    @GameTest(template = "empty")
    public static void theOverrideSurvivesAReloadButWaitsForItsEnd(GameTestHelper helper)
            throws CommandSyntaxException {
        MinecraftServer server = server(helper);
        ErisCommandDispatcher fresh = new ErisCommandDispatcher();
        fresh.register(
                Commands.literal("gamemode").then(Commands.literal("survival").executes(c -> 1)));
        ErisCommandDispatcher.sealVanilla(fresh);
        List<String> seen = new ArrayList<>();
        List<String> replies = new ArrayList<>();
        ErisGameBridge bridge = bridge(helper);
        Subscription registration = registerRecording(bridge, "gamemode", "essentialsg", seen);
        try {
            NeoForge.EVENT_BUS.post(
                    new RegisterCommandsEvent(
                            fresh,
                            Commands.CommandSelection.DEDICATED,
                            CommandBuildContext.simple(
                                    server.registryAccess(),
                                    server.getWorldData().enabledFeatures())));
            require(helper, fresh.getRoot().overlay().isEmpty(), "shadowed during the event");
            // What a function compiled now binds to.
            ParseResults<CommandSourceStack> compiled =
                    fresh.parse("gamemode survival", console(helper, replies));
            require(
                    helper,
                    compiled.getContext().getNodes().get(0).getNode()
                            == fresh.getRoot().rawChild("gamemode"),
                    "a function would bind to the plugin node");
            require(
                    helper,
                    fresh.getRoot().getChild("essentialsg:gamemode") != null,
                    "the namespaced way in is missing in the new dispatcher");

            bridge.applyCommandOverlays(fresh);

            fresh.execute("gamemode creative", console(helper, replies));
            require(
                    helper,
                    seen.equals(List.of("gamemode|creative")),
                    "the plugin does not own /gamemode in the new dispatcher: " + seen);
            require(
                    helper,
                    fresh.parse("minecraft:gamemode survival", console(helper, replies))
                                    .getReader()
                                    .canRead()
                            == false,
                    "minecraft:gamemode is missing in the new dispatcher");
            // The compiled function keeps running vanilla: its nodes are the raw ones.
            require(
                    helper,
                    compiled.getContext().getNodes().get(0).getNode()
                            == fresh.getRoot().rawChild("gamemode"),
                    "the raw node changed");
        } finally {
            registration.close();
            bridge.close();
        }
        helper.succeed();
    }
}
