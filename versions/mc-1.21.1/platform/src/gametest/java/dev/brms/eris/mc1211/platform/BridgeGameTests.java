// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.api.permission.ErisPermissions;
import dev.brms.eris.bridge.OfflinePlayerBridge;
import dev.brms.eris.bridge.PermissionDefault;
import dev.brms.eris.bridge.PermissionNodeSpec;
import dev.brms.eris.bridge.PermissionProvider;
import dev.brms.eris.bridge.PermissionsBridge;
import dev.brms.eris.bridge.ProfileBan;
import dev.brms.eris.bridge.ProviderKind;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.TickStats;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.mc1211.platform.bridge.ErisGameBridge;
import dev.brms.eris.mc1211.platform.bridge.PermissionService;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.IpBanListEntry;
import net.minecraft.server.players.UserBanListEntry;
import net.minecraft.server.players.UserWhiteListEntry;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.server.permission.events.PermissionGatherEvent;
import net.neoforged.neoforge.server.permission.handler.IPermissionHandler;
import net.neoforged.neoforge.server.permission.handler.IPermissionHandlerFactory;
import net.neoforged.neoforge.server.permission.nodes.PermissionNode;
import net.neoforged.neoforge.server.permission.nodes.PermissionTypes;

/**
 * In-game tests of the M1 bridges (permissions, offline players, profiles, server info) against the
 * live game bridge that the plugin service created for the fixture plugins.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BridgeGameTests {

    private BridgeGameTests() {}

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static PermissionNodeSpec spec(String node, PermissionDefault def, ProviderKind owner) {
        return new PermissionNodeSpec(node, "test node", def, owner);
    }

    private static PermissionProvider answers(String node, Tri answer) {
        return (subject, asked) -> asked.equals(node) ? answer : Tri.UNDEFINED;
    }

    /**
     * The permission service exists independently of plugins, and a mod that registers through the
     * public API (a stand-in for a custom "areas permissions" mod with its own groups) manages mod
     * command nodes, plugin nodes and unregistered nodes alike (ADR-014, Amendment A).
     */
    @GameTest(template = "empty")
    public static void permissionModManagesNodesThroughThePublicApi(GameTestHelper helper) {
        PermissionsBridge permissions = PermissionService.permissions();
        require(helper, permissions != null, "the permission service is not installed");
        UUID member = UUID.randomUUID();
        UUID outsider = UUID.randomUUID();
        String pluginNode = "eristest.areas.plugin";
        permissions.registerNode(spec(pluginNode, PermissionDefault.FALSE, ProviderKind.PLUGIN));
        // A group "builders" holds a mod command and a plugin node; "outsider" is denied
        // explicitly.
        PermissionProvider areas =
                (subject, node) -> {
                    if (subject.equals(member)
                            && (node.equals("command.gamemode") || node.equals(pluginNode))) {
                        return Tri.TRUE;
                    }
                    return subject.equals(outsider) && node.equals(pluginNode)
                            ? Tri.FALSE
                            : Tri.UNDEFINED;
                };
        Subscription registration = ErisPermissions.get().addProvider(areas);
        try {
            require(
                    helper,
                    permissions.check(member, "command.gamemode") == Tri.TRUE,
                    "group grants a mod command node");
            require(
                    helper,
                    permissions.checkExplicit(member, pluginNode) == Tri.TRUE,
                    "group grants a plugin node");
            require(
                    helper,
                    permissions.checkExplicit(outsider, pluginNode) == Tri.FALSE,
                    "explicit deny");
            require(
                    helper,
                    permissions.checkExplicit(UUID.randomUUID(), "command.gamemode")
                            == Tri.UNDEFINED,
                    "no opinion stays UNDEFINED, DEFAULT is never asked");
            require(
                    helper,
                    permissions.check(UUID.randomUUID(), "command.gamemode") == Tri.FALSE,
                    "check falls back to DEFAULT for a non-operator");
            // A failing mod provider is ignored.
            Subscription failing =
                    ErisPermissions.get()
                            .addProvider((s, n) -> {
                                throw new IllegalStateException("boom");
                            });
            try {
                require(
                        helper,
                        permissions.checkExplicit(member, pluginNode) == Tri.TRUE,
                        "a throwing provider does not break the others");
            } finally {
                failing.close();
            }
        } finally {
            registration.close();
            permissions.unregisterNode(pluginNode);
        }
        require(
                helper,
                permissions.checkExplicit(member, "command.gamemode") == Tri.UNDEFINED,
                "closed registration");
        helper.succeed();
    }

    /** The plugin side ({@code PLUGIN} kind) also answers explicit questions in the owner order. */
    @GameTest(template = "empty")
    public static void explicitCheckSkipsDefaultAndFollowsOwnerOrder(GameTestHelper helper) {
        PermissionsBridge permissions = bridge(helper).permissions();
        UUID subject = UUID.randomUUID();
        String node = "eristest.explicit.node";
        permissions.registerNode(spec(node, PermissionDefault.TRUE, ProviderKind.PLUGIN));
        List<Subscription> subscriptions = new ArrayList<>();
        try {
            require(helper, permissions.check(subject, node) == Tri.TRUE, "DEFAULT grants");
            require(
                    helper,
                    permissions.checkExplicit(subject, node) == Tri.UNDEFINED,
                    "checkExplicit ignores DEFAULT");
            subscriptions.add(
                    permissions.addProvider(ProviderKind.PLUGIN, answers(node, Tri.FALSE)));
            require(
                    helper,
                    permissions.checkExplicit(subject, node) == Tri.FALSE,
                    "plugin deny is explicit");
        } finally {
            subscriptions.forEach(Subscription::close);
            permissions.unregisterNode(node);
        }
        helper.succeed();
    }

    /**
     * ADR-014 Amendment D.5: {@code checkKind} is asked from permission checks, so it allocates
     * nothing while no provider of the kind has an opinion.
     */
    @GameTest(template = "empty")
    @SuppressWarnings("try") // the subscription only needs to be open
    public static void checkKindAllocatesNothingWithoutAnOpinion(GameTestHelper helper) {
        PermissionsBridge permissions = bridge(helper).permissions();
        UUID subject = UUID.randomUUID();
        com.sun.management.ThreadMXBean bean =
                (com.sun.management.ThreadMXBean)
                        java.lang.management.ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().threadId();
        try (Subscription silent =
                permissions.addProvider(ProviderKind.MOD, (s, n) -> Tri.UNDEFINED)) {
            int iterations = 1_000_000;
            boolean sink = false;
            for (int i = 0; i < iterations; i++) {
                sink |=
                        permissions
                                .checkKind(ProviderKind.MOD, subject, "eristest.alloc")
                                .isDefined();
            }
            long before = bean.getThreadAllocatedBytes(thread);
            for (int i = 0; i < iterations; i++) {
                sink |=
                        permissions
                                .checkKind(ProviderKind.MOD, subject, "eristest.alloc")
                                .isDefined();
            }
            double perCall = (double) (bean.getThreadAllocatedBytes(thread) - before) / iterations;
            require(helper, !sink, "nobody has an opinion");
            require(helper, perCall < 0.01, "checkKind allocates " + perCall + " B/op");
        }
        helper.succeed();
    }

    /** The first answer wins in the order of the node's owner; DEFAULT is always last. */
    @GameTest(template = "empty")
    public static void permissionOrderFollowsTheNodeOwner(GameTestHelper helper) {
        PermissionsBridge permissions = bridge(helper).permissions();
        UUID subject = UUID.randomUUID();
        String pluginNode = "eristest.order.plugin";
        String modNode = "eristest.order.mod";
        List<Subscription> subscriptions = new ArrayList<>();
        try {
            permissions.registerNode(
                    spec(pluginNode, PermissionDefault.FALSE, ProviderKind.PLUGIN));
            permissions.registerNode(spec(modNode, PermissionDefault.FALSE, ProviderKind.MOD));
            require(helper, permissions.check(subject, pluginNode) == Tri.FALSE, "default FALSE");

            subscriptions.add(
                    permissions.addProvider(ProviderKind.MOD, answers(pluginNode, Tri.TRUE)));
            require(
                    helper,
                    permissions.check(subject, pluginNode) == Tri.TRUE,
                    "MOD beats DEFAULT");
            subscriptions.add(
                    permissions.addProvider(ProviderKind.PLUGIN, answers(pluginNode, Tri.FALSE)));
            require(
                    helper,
                    permissions.check(subject, pluginNode) == Tri.FALSE,
                    "PLUGIN beats MOD on a plugin node");

            subscriptions.add(
                    permissions.addProvider(ProviderKind.MOD, answers(modNode, Tri.TRUE)));
            require(
                    helper,
                    permissions.check(subject, modNode) == Tri.TRUE,
                    "a mod decides a mod node no plugin has an opinion on");
            Subscription plugin =
                    permissions.addProvider(ProviderKind.PLUGIN, answers(modNode, Tri.FALSE));
            subscriptions.add(plugin);
            require(
                    helper,
                    permissions.check(subject, modNode) == Tri.FALSE,
                    "PLUGIN beats MOD on a mod node");
            require(
                    helper,
                    permissions.checkKind(ProviderKind.MOD, subject, modNode) == Tri.TRUE,
                    "checkKind(MOD) never consults the plugin provider");
            require(
                    helper,
                    permissions.checkKind(ProviderKind.PLUGIN, subject, modNode) == Tri.FALSE,
                    "checkKind(PLUGIN) never consults the mod provider");
            require(
                    helper,
                    permissions.checkKind(ProviderKind.MOD, subject, "eristest.nobody")
                            == Tri.UNDEFINED,
                    "checkKind never answers from DEFAULT");

            // The check is safe from any thread.
            AtomicReference<Tri> fromOtherThread = new AtomicReference<>();
            Thread other =
                    new Thread(() -> fromOtherThread.set(permissions.check(subject, modNode)));
            other.start();
            other.join();
            require(helper, fromOtherThread.get() == Tri.FALSE, "check from another thread");
        } catch (InterruptedException e) {
            helper.fail("interrupted");
        } finally {
            subscriptions.forEach(Subscription::close);
            permissions.unregisterNode(pluginNode);
            permissions.unregisterNode(modNode);
        }
        require(helper, permissions.check(subject, "eristest.order.gone") == Tri.FALSE, "closed");
        // Node names are case-insensitive, as in Bukkit.
        try {
            permissions.registerNode(
                    spec("EristTest.Case.Node", PermissionDefault.TRUE, ProviderKind.PLUGIN));
            require(
                    helper,
                    permissions.check(subject, "eristtest.case.node") == Tri.TRUE,
                    "registry lookup ignores case");
        } finally {
            permissions.unregisterNode("ERISTTEST.case.NODE");
        }
        require(
                helper,
                permissions.node("eristtest.case.node").isEmpty(),
                "unregister ignores case");
        helper.succeed();
    }

    /** A provider that throws is ignored and never reaches the caller. */
    @GameTest(template = "empty")
    public static void aThrowingProviderIsIgnored(GameTestHelper helper) {
        PermissionsBridge permissions = bridge(helper).permissions();
        Subscription subscription =
                permissions.addProvider(
                        ProviderKind.PLUGIN,
                        (subject, node) -> {
                            throw new IllegalStateException("expected by the test");
                        });
        try {
            Tri answer = permissions.check(UUID.randomUUID(), "eristest.throws");
            require(helper, answer == Tri.FALSE, "falls through to the default, got " + answer);
        } finally {
            subscription.close();
        }
        helper.succeed();
    }

    /** Ops hold unregistered nodes, node defaults follow op status, and an explicit FALSE wins. */
    @GameTest(template = "empty")
    public static void opStatusDefaultsAndOverrides(GameTestHelper helper) {
        PermissionsBridge permissions = bridge(helper).permissions();
        UUID subject = UUID.randomUUID();
        String opNode = "eristest.op.opnode";
        String notOp = "eristest.op.notopnode";
        List<Subscription> subscriptions = new ArrayList<>();
        try {
            permissions.registerNode(spec(opNode, PermissionDefault.OP, ProviderKind.PLUGIN));
            permissions.registerNode(spec(notOp, PermissionDefault.NOT_OP, ProviderKind.PLUGIN));
            require(helper, !permissions.isOp(subject), "not op yet");
            require(helper, permissions.check(subject, "eristest.op.free") == Tri.FALSE, "unreg");
            require(helper, permissions.check(subject, opNode) == Tri.FALSE, "OP node, not op");
            require(helper, permissions.check(subject, notOp) == Tri.TRUE, "NOT_OP node, not op");

            permissions.setOp(subject, true);
            require(helper, permissions.isOp(subject), "op after setOp");
            require(helper, permissions.check(subject, "eristest.op.free") == Tri.TRUE, "unreg op");
            require(helper, permissions.check(subject, opNode) == Tri.TRUE, "OP node, op");
            require(helper, permissions.check(subject, notOp) == Tri.FALSE, "NOT_OP node, op");

            AtomicReference<Boolean> seen = new AtomicReference<>();
            Thread other = new Thread(() -> seen.set(permissions.isOp(subject)));
            other.start();
            other.join();
            require(helper, Boolean.TRUE.equals(seen.get()), "isOp from another thread");

            // An explicit FALSE from a plugin provider beats op status.
            subscriptions.add(
                    permissions.addProvider(ProviderKind.PLUGIN, answers(opNode, Tri.FALSE)));
            require(helper, permissions.check(subject, opNode) == Tri.FALSE, "explicit FALSE");
        } catch (InterruptedException e) {
            helper.fail("interrupted");
        } finally {
            subscriptions.forEach(Subscription::close);
            permissions.setOp(subject, false);
            permissions.unregisterNode(opNode);
            permissions.unregisterNode(notOp);
        }
        require(helper, !permissions.isOp(subject), "not op after cleanup");
        helper.succeed();
    }

    /** Plugin command checks and {@code PlayerBridge.hasPermission} go through the bridge. */
    @GameTest(template = "empty")
    @SuppressWarnings("removal")
    public static void playerPermissionUsesTheBridge(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Subscription subscription = null;
        try {
            var wrapped = bridge.player(player.getUUID()).orElseThrow();
            require(helper, !wrapped.hasPermission("eristest.player.node"), "denied by default");
            subscription =
                    bridge.permissions()
                            .addProvider(
                                    ProviderKind.PLUGIN, answers("eristest.player.node", Tri.TRUE));
            require(helper, wrapped.hasPermission("eristest.player.node"), "granted by provider");
        } finally {
            if (subscription != null) {
                subscription.close();
            }
            server(helper).getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /** Synthetic {@code Nodes} event: plugin nodes are added, mod nodes win and are mirrored. */
    @GameTest(template = "empty")
    public static void gatherEventRegistersPluginNodes(GameTestHelper helper) {
        PermissionsBridge permissions = bridge(helper).permissions();
        String plugin = "eristest.gather.fly";
        String noDot = "EristTestNoDot";
        String clash = "eristest.gather.clash";
        String modOnly = "eristest.gather.modonly";
        try {
            permissions.registerNode(spec(plugin, PermissionDefault.OP, ProviderKind.PLUGIN));
            permissions.registerNode(spec(noDot, PermissionDefault.TRUE, ProviderKind.PLUGIN));
            permissions.registerNode(spec(clash, PermissionDefault.TRUE, ProviderKind.PLUGIN));
            permissions.registerNode(
                    spec("bad node*", PermissionDefault.TRUE, ProviderKind.PLUGIN));

            PermissionGatherEvent.Nodes event = new PermissionGatherEvent.Nodes();
            event.addNodes(
                    booleanNode("eristest", "gather.clash"),
                    booleanNode("eristest", "gather.modonly"));
            NeoForge.EVENT_BUS.post(event);

            PermissionNode<?> flyNode = find(event, plugin);
            PermissionNode<?> noDotNode = find(event, "bukkit.eristtestnodot");
            require(helper, flyNode != null, "plugin node was not added: " + names(event));
            require(
                    helper,
                    noDotNode != null,
                    "dotless plugin node was not added: " + names(event));
            require(
                    helper,
                    PermissionTypes.BOOLEAN.equals(flyNode.getType())
                            && flyNode.getDynamics().length == 0,
                    "plugin node must be a plain boolean node");
            require(helper, find(event, "bukkit.bad node*") == null, "unmirrorable node was added");
            require(helper, count(event, clash) == 1, "the mod's node must stay the only one");

            require(
                    helper,
                    permissions.node(clash).orElseThrow().owner() == ProviderKind.MOD,
                    "a clashing node is MOD-owned");
            require(
                    helper,
                    permissions.node(modOnly).orElseThrow().owner() == ProviderKind.MOD,
                    "mod node is mirrored as MOD-owned");

            // The default resolver reads only the node default and op status (no recursion).
            @SuppressWarnings("unchecked")
            PermissionNode<Boolean> fly = (PermissionNode<Boolean>) flyNode;
            UUID subject = UUID.randomUUID();
            require(
                    helper,
                    Boolean.FALSE.equals(fly.getDefaultResolver().resolve(null, subject)),
                    "OP default, not op");
            permissions.setOp(subject, true);
            try {
                require(
                        helper,
                        Boolean.TRUE.equals(fly.getDefaultResolver().resolve(null, subject)),
                        "OP default, op");
            } finally {
                permissions.setOp(subject, false);
            }
        } finally {
            permissions.unregisterNode(plugin);
            permissions.unregisterNode(noDot);
            permissions.unregisterNode(clash);
            permissions.unregisterNode(modOnly);
            permissions.unregisterNode("bad node*");
        }
        helper.succeed();
    }

    /** The {@code eris:bridge} factory routes plugin nodes through the whole chain. */
    @GameTest(template = "empty")
    @SuppressWarnings("removal")
    public static void bridgeHandlerRoutesPluginNodes(GameTestHelper helper) {
        PermissionsBridge permissions = bridge(helper).permissions();
        String plugin = "eristest.handler.node";
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Subscription subscription = null;
        try {
            permissions.registerNode(spec(plugin, PermissionDefault.FALSE, ProviderKind.PLUGIN));
            PermissionGatherEvent.Nodes nodes = new PermissionGatherEvent.Nodes();
            NeoForge.EVENT_BUS.post(nodes);
            PermissionGatherEvent.Handler handlers = new PermissionGatherEvent.Handler();
            NeoForge.EVENT_BUS.post(handlers);

            IPermissionHandlerFactory factory =
                    handlers.getAvailablePermissionHandlerFactories()
                            .get(ResourceLocation.fromNamespaceAndPath("eris", "bridge"));
            require(helper, factory != null, "eris:bridge is not offered");
            IPermissionHandler handler = factory.create(nodes.getNodes());
            require(
                    helper,
                    handler.getIdentifier().toString().equals("eris:bridge"),
                    "identifier " + handler.getIdentifier());

            @SuppressWarnings("unchecked")
            PermissionNode<Boolean> node = (PermissionNode<Boolean>) find(nodes, plugin);
            require(helper, node != null, "node missing");
            require(helper, !handler.getPermission(player, node), "default FALSE");
            subscription = permissions.addProvider(ProviderKind.PLUGIN, answers(plugin, Tri.TRUE));
            require(helper, handler.getPermission(player, node), "plugin provider answer");
            require(
                    helper,
                    handler.getOfflinePermission(UUID.randomUUID(), node),
                    "the chain answers for an offline subject too");
        } finally {
            if (subscription != null) {
                subscription.close();
            }
            permissions.unregisterNode(plugin);
            server(helper).getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * ADR-014 amendment, ADR-021: a node a mod registered and asks {@code PermissionAPI} about
     * directly (spark's {@code spark.tps}) is answered by {@code eris:bridge} through the chain, so
     * a plugin permission manager reaches it; with no opinion the node's own default stays in
     * charge (op level 4 for spark), and a denial reaches an operator.
     */
    @GameTest(template = "empty")
    @SuppressWarnings({"removal", "try"}) // try: a subscription that only needs to be open
    public static void bridgeHandlerAnswersModNodesLikeSpark(GameTestHelper helper) {
        PermissionsBridge permissions = bridge(helper).permissions();
        String sparkNode = "eristestspark.tps";
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Subscription grant = null;
        try {
            // A boolean node that, like spark's, is true for an operator and false otherwise.
            PermissionNode<Boolean> mod =
                    new PermissionNode<>(
                            "eristestspark",
                            "tps",
                            PermissionTypes.BOOLEAN,
                            (p, uuid, context) -> p != null && p.hasPermissions(4));
            PermissionGatherEvent.Nodes nodes = new PermissionGatherEvent.Nodes();
            nodes.addNodes(mod);
            NeoForge.EVENT_BUS.post(nodes);
            PermissionGatherEvent.Handler handlers = new PermissionGatherEvent.Handler();
            NeoForge.EVENT_BUS.post(handlers);
            IPermissionHandler handler =
                    handlers.getAvailablePermissionHandlerFactories()
                            .get(ResourceLocation.fromNamespaceAndPath("eris", "bridge"))
                            .create(nodes.getNodes());
            require(
                    helper,
                    permissions.node(sparkNode).orElseThrow().owner() == ProviderKind.MOD,
                    "the mod node is mirrored as MOD-owned");

            require(helper, !handler.getPermission(player, mod), "no opinion, not op: default");
            grant = permissions.addProvider(ProviderKind.PLUGIN, answers(sparkNode, Tri.TRUE));
            require(
                    helper,
                    handler.getPermission(player, mod),
                    "plugin manager grants the mod node");
            require(
                    helper,
                    handler.getOfflinePermission(UUID.randomUUID(), mod),
                    "also for an offline subject");
            grant.close();
            grant = permissions.addProvider(ProviderKind.PLUGIN, answers(sparkNode, Tri.FALSE));
            require(helper, !handler.getPermission(player, mod), "plugin manager denies");
            try (Subscription permissionMod =
                    permissions.addProvider(ProviderKind.MOD, answers(sparkNode, Tri.TRUE))) {
                require(
                        helper,
                        !handler.getPermission(player, mod),
                        "the plugin outranks a mod provider through the handler too");
            }
            grant.close();
            grant = null;
            require(
                    helper,
                    handler.getPermission(player, mod)
                            == mod.getDefaultResolver().resolve(player, player.getUUID()),
                    "no provider: the node's own default resolver decides");
        } finally {
            if (grant != null) {
                grant.close();
            }
            permissions.unregisterNode(sparkNode);
            server(helper).getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /**
     * Real spark node names (ADR-014 Amendment B, ADR-021): a plugin permission manager granting
     * {@code spark.profiler} reaches the node through {@code eris:bridge} for a non-operator, a
     * denial reaches an operator, and the other spark node is untouched. The silent-handler rule (a
     * value equal to the node default is no opinion) is covered by {@code NodeAnswersTest}: the
     * active handler cannot be switched inside a GameTest server.
     */
    @GameTest(template = "empty")
    @SuppressWarnings("removal")
    public static void pluginManagerGrantsRealSparkNodes(GameTestHelper helper) {
        PermissionsBridge permissions = bridge(helper).permissions();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Subscription grant = null;
        try {
            PermissionNode<Boolean> profiler =
                    new PermissionNode<>(
                            "spark",
                            "profiler",
                            PermissionTypes.BOOLEAN,
                            (p, uuid, context) -> p != null && p.hasPermissions(4));
            PermissionNode<Boolean> tps =
                    new PermissionNode<>(
                            "spark",
                            "tps",
                            PermissionTypes.BOOLEAN,
                            (p, uuid, context) -> p != null && p.hasPermissions(4));
            PermissionGatherEvent.Nodes nodes = new PermissionGatherEvent.Nodes();
            nodes.addNodes(profiler, tps);
            NeoForge.EVENT_BUS.post(nodes);
            PermissionGatherEvent.Handler handlers = new PermissionGatherEvent.Handler();
            NeoForge.EVENT_BUS.post(handlers);
            IPermissionHandler handler =
                    handlers.getAvailablePermissionHandlerFactories()
                            .get(ResourceLocation.fromNamespaceAndPath("eris", "bridge"))
                            .create(nodes.getNodes());

            require(helper, !handler.getPermission(player, profiler), "silent: default false");
            grant =
                    permissions.addProvider(
                            ProviderKind.PLUGIN, answers("spark.profiler", Tri.TRUE));
            require(
                    helper,
                    handler.getPermission(player, profiler),
                    "grant reaches spark.profiler");
            require(helper, !handler.getPermission(player, tps), "spark.tps is untouched");
            grant.close();
            grant = permissions.addProvider(ProviderKind.PLUGIN, answers("spark.tps", Tri.FALSE));
            require(helper, !handler.getPermission(player, tps), "a denial is an answer");
        } finally {
            if (grant != null) {
                grant.close();
            }
            permissions.unregisterNode("spark.profiler");
            permissions.unregisterNode("spark.tps");
            server(helper).getPlayerList().remove(player);
        }
        helper.succeed();
    }

    private static PermissionNode<Boolean> booleanNode(String mod, String name) {
        return new PermissionNode<>(mod, name, PermissionTypes.BOOLEAN, (p, u, c) -> false);
    }

    private static PermissionNode<?> find(PermissionGatherEvent.Nodes event, String name) {
        return event.getNodes().stream()
                .filter(n -> n.getNodeName().equals(name))
                .findFirst()
                .orElse(null);
    }

    private static long count(PermissionGatherEvent.Nodes event, String name) {
        return event.getNodes().stream().filter(n -> n.getNodeName().equals(name)).count();
    }

    private static List<String> names(PermissionGatherEvent.Nodes event) {
        return event.getNodes().stream().map(PermissionNode::getNodeName).toList();
    }

    /** Whitelist, ban and name lookups through the vanilla lists, with no Mixin. */
    @GameTest(template = "empty")
    public static void offlinePlayersReadTheServerLists(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        MinecraftServer server = server(helper);
        UUID uuid = UUID.randomUUID();
        GameProfile profile = new GameProfile(uuid, "EristTestPlayer");
        OfflinePlayerBridge player = bridge.offlinePlayers().byUuid(uuid);
        try {
            require(helper, player.name().isEmpty(), "unknown player has no name");
            require(helper, !player.hasPlayedBefore() && !player.isOnline(), "never played");
            require(helper, player.firstPlayed() == 0L && player.lastPlayed() == 0L, "no times");
            require(helper, bridge.offlinePlayers().byName("EristTestPlayer").isEmpty(), "absent");

            server.getPlayerList().getWhiteList().add(new UserWhiteListEntry(profile));
            require(helper, player.isWhitelisted(), "whitelisted");
            require(helper, player.name().orElse("").equals("EristTestPlayer"), "name from list");
            require(
                    helper,
                    bridge.offlinePlayers()
                                    .byName("eristtestplayer")
                                    .map(OfflinePlayerBridge::uuid)
                                    .orElse(null)
                            == uuid,
                    "byName is case-insensitive");
            require(
                    helper,
                    bridge.offlinePlayers().whitelisted().stream()
                            .anyMatch(p -> p.uuid().equals(uuid)),
                    "whitelisted() lists it");
            require(
                    helper,
                    bridge.profiles().cached("EristTestPlayer").map(d -> d.uuid()).orElse(null)
                            == uuid,
                    "profile cached by name");
            player.setWhitelisted(false);
            require(helper, !player.isWhitelisted(), "removed from the whitelist");

            require(helper, !player.isBanned(), "not banned");
            server.getPlayerList().getBans().add(new UserBanListEntry(profile));
            require(helper, player.isBanned(), "banned");
            require(
                    helper,
                    bridge.offlinePlayers().banned().stream().anyMatch(p -> p.uuid().equals(uuid)),
                    "banned() lists it");
            List<ProfileBan> bans = bridge.serverInfo().profileBans();
            require(
                    helper,
                    bans.stream()
                            .anyMatch(b ->
                                    b.uuid().equals(uuid)
                                            && b.entry().target().equals("EristTestPlayer")
                                            && b.entry().expires().isEmpty()),
                    "profileBans() lists it: " + bans);
            require(
                    helper,
                    bridge.offlinePlayers().known().stream().anyMatch(p -> p.uuid().equals(uuid)),
                    "known() includes listed players");

            IpBanListEntry ip = new IpBanListEntry("203.0.113.9");
            server.getPlayerList().getIpBans().add(ip);
            require(helper, bridge.serverInfo().isIpBanned("203.0.113.9"), "ip banned");
            require(
                    helper,
                    bridge.serverInfo().bannedIps().stream()
                            .anyMatch(b -> b.target().equals("203.0.113.9")),
                    "bannedIps() lists it");
        } finally {
            server.getPlayerList().getWhiteList().remove(profile);
            server.getPlayerList().getBans().remove(profile);
            server.getPlayerList().getIpBans().remove("203.0.113.9");
        }
        require(helper, !player.isBanned() && !player.isWhitelisted(), "cleaned up");
        helper.succeed();
    }

    /** A player that is online is found by name and UUID, with its live profile. */
    @GameTest(template = "empty")
    @SuppressWarnings("removal")
    public static void onlinePlayersAreVisibleOffline(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        // A name of its own: byName answers the first online player with a name, and other tests
        // leave the game's "test-mock-player" online.
        ServerPlayer player = namedPlayer(helper, "eris-visible");
        try {
            OfflinePlayerBridge offline = bridge.offlinePlayers().byUuid(player.getUUID());
            // Paper decides hasPlayedBefore at join: a brand-new player is "not played before" for
            // the
            // whole first session (see EntityOwnershipGameTests).
            require(helper, offline.isOnline() && !offline.hasPlayedBefore(), "online, new");
            require(
                    helper,
                    offline.name().orElse("").equals(player.getGameProfile().getName()),
                    "name");
            require(helper, offline.player().isPresent(), "player() resolves");
            require(
                    helper,
                    bridge.offlinePlayers()
                            .byName(player.getGameProfile().getName())
                            .map(OfflinePlayerBridge::uuid)
                            .orElse(null)
                            .equals(player.getUUID()),
                    "byName finds the online player");
            require(
                    helper,
                    bridge.profiles()
                            .ofPlayer(player.getUUID())
                            .orElseThrow()
                            .name()
                            .equals(player.getGameProfile().getName()),
                    "ofPlayer");
        } finally {
            server(helper).getPlayerList().remove(player);
        }
        helper.succeed();
    }

    private static ServerPlayer namedPlayer(GameTestHelper helper, String name) {
        var cookie =
                net.minecraft.server.network.CommonListenerCookie.createInitial(
                        new GameProfile(UUID.randomUUID(), name), false);
        ServerPlayer player =
                new ServerPlayer(
                        server(helper),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        var connection =
                new net.minecraft.network.Connection(
                        net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection);
        server(helper).getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    /** Server facts and tick statistics. */
    @GameTest(template = "empty")
    public static void serverInfoReportsTheServer(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        MinecraftServer server = server(helper);
        var info = bridge.serverInfo();
        require(helper, info.maxPlayers() == server.getMaxPlayers(), "maxPlayers");
        require(helper, info.port() == server.getPort(), "port");
        require(
                helper,
                info.motd().equals(server.getMotd() == null ? "" : server.getMotd()),
                "motd");
        require(helper, info.worldContainer().isAbsolute(), "worldContainer is absolute");
        require(
                helper,
                info.pluginsFolder().equals(info.worldContainer().resolve("plugins")),
                "pluginsFolder " + info.pluginsFolder());
        require(
                helper,
                info.whitelistEnforced() == server.getPlayerList().isUsingWhitelist(),
                "whitelistEnforced");
        TickStats stats = info.tickStats();
        require(
                helper,
                stats.tps1() > 0
                        && stats.tps1() <= 20.0001
                        && stats.tps5() <= 20.0001
                        && stats.tps15() <= 20.0001
                        && stats.mspt() >= 0,
                "tick stats " + stats);
        require(
                helper,
                info.broadcast("eris test broadcast") >= 1,
                "broadcast reaches the console");
        require(
                helper,
                info.broadcast("eris test broadcast", "eristest.nobody.has.this") == 1,
                "permission broadcast reaches only the console");
        helper.succeed();
    }

    /**
     * A plugin registers a permission in onEnable, after PermissionAPI gathered its nodes (it
     * cannot gather again): a MOD provider is told through onNodeRegistered and check answers
     * correctly.
     */
    @GameTest(template = "empty")
    public static void aNodeRegisteredAfterTheGatherReachesModProviders(GameTestHelper helper) {
        var permissions = dev.brms.eris.mc1211.platform.bridge.PermissionService.permissions();
        java.util.List<String> told = new java.util.concurrent.CopyOnWriteArrayList<>();
        UUID subject = UUID.randomUUID();
        PermissionProvider mod =
                new PermissionProvider() {
                    @Override
                    public Tri check(UUID s, String node) {
                        return node.equals("eristest.late.node") ? Tri.TRUE : Tri.UNDEFINED;
                    }

                    @Override
                    public void onNodeRegistered(PermissionNodeSpec registered) {
                        told.add(registered.node());
                    }
                };
        Subscription subscription = ErisPermissions.get().addProvider(mod);
        try {
            permissions.registerNode(
                    spec("eristest.late.node", PermissionDefault.FALSE, ProviderKind.PLUGIN));
            if (!told.contains("eristest.late.node")) {
                helper.fail("the MOD provider was not told: " + told);
            }
            if (permissions.node("eristest.late.node").isEmpty()) {
                helper.fail("the node is in the registry");
            }
            if (permissions.check(subject, "eristest.late.node") != Tri.TRUE) {
                helper.fail("a plugin node answers through the MOD provider");
            }
        } finally {
            subscription.close();
            permissions.unregisterNode("eristest.late.node");
        }
        helper.succeed();
    }
}
