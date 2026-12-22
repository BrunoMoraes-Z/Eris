// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.PermissionDefault;
import dev.brms.eris.bridge.PermissionNodeSpec;
import dev.brms.eris.bridge.PermissionProvider;
import dev.brms.eris.bridge.PermissionsBridge;
import dev.brms.eris.bridge.ProviderKind;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import java.lang.management.ManagementFactory;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.server.permission.events.PermissionGatherEvent;
import net.neoforged.neoforge.server.permission.handler.DefaultPermissionHandler;
import net.neoforged.neoforge.server.permission.handler.IPermissionHandler;
import net.neoforged.neoforge.server.permission.handler.IPermissionHandlerFactory;
import net.neoforged.neoforge.server.permission.nodes.PermissionDynamicContext;
import net.neoforged.neoforge.server.permission.nodes.PermissionDynamicContextKey;
import net.neoforged.neoforge.server.permission.nodes.PermissionNode;
import net.neoforged.neoforge.server.permission.nodes.PermissionTypes;

/**
 * The {@code eris:bridge} handler over a recording delegate (ADR-014, Amendment E.4) and the gate
 * names of {@code hasPermission} (D.9).
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // try: a subscription that only needs to be open
public final class PermissionHandlerGameTests {

    private static final PermissionDynamicContext<?>[] NO_CONTEXT = {};
    private static final ResourceLocation RECORDING =
            ResourceLocation.fromNamespaceAndPath("eristest", "recording");
    private static final String PREFIX = "eristest.e4.";

    private PermissionHandlerGameTests() {}

    // ---- fixtures ------------------------------------------------------------------------------

    /** Answers like the default handler and remembers what it was asked. */
    private static class Recording implements IPermissionHandler {
        final DefaultPermissionHandler answers;
        final Set<PermissionNode<?>> registered;
        int calls;
        ServerPlayer player;
        PermissionDynamicContext<?>[] context;
        Object result;

        Recording(Collection<PermissionNode<?>> nodes) {
            answers = new DefaultPermissionHandler(nodes);
            registered = answers.getRegisteredNodes();
        }

        @Override
        public ResourceLocation getIdentifier() {
            return RECORDING;
        }

        @Override
        public Set<PermissionNode<?>> getRegisteredNodes() {
            return registered;
        }

        @Override
        public <T> T getPermission(
                ServerPlayer player,
                PermissionNode<T> node,
                PermissionDynamicContext<?>... context) {
            if (!registered.contains(node)) {
                throw new IllegalStateException("never registered here: " + node.getNodeName());
            }
            calls++;
            this.player = player;
            this.context = context;
            T value = answers.getPermission(player, node, context);
            result = value;
            return value;
        }

        @Override
        public <T> T getOfflinePermission(
                UUID player, PermissionNode<T> node, PermissionDynamicContext<?>... context) {
            calls++;
            this.context = context;
            return answers.getOfflinePermission(player, node, context);
        }
    }

    private record Wrapped(IPermissionHandler handler, PermissionGatherEvent.Nodes nodes) {
        @SuppressWarnings("unchecked")
        PermissionNode<Boolean> node(String name) {
            return (PermissionNode<Boolean>)
                    nodes.getNodes().stream()
                            .filter(n -> n.getNodeName().equals(name))
                            .findFirst()
                            .orElseThrow();
        }
    }

    /**
     * An {@code eris:bridge} handler over {@code delegate}: {@code mods} pass the gather event and
     * are mirrored, {@code extra} only reach the delegate.
     */
    private static Wrapped wrap(
            IPermissionHandlerFactory delegate,
            Collection<PermissionNode<?>> extra,
            PermissionNode<?>... mods) {
        PermissionGatherEvent.Nodes nodes = new PermissionGatherEvent.Nodes();
        nodes.addNodes(mods);
        NeoForge.EVENT_BUS.post(nodes);
        PermissionGatherEvent.Handler handlers = new PermissionGatherEvent.Handler();
        handlers.addPermissionHandler(RECORDING, delegate);
        NeoForge.EVENT_BUS.post(handlers);
        List<PermissionNode<?>> all = new ArrayList<>(nodes.getNodes());
        all.addAll(extra);
        String previous = System.getProperty(ErisBridgeHandler.DELEGATE_PROPERTY);
        System.setProperty(ErisBridgeHandler.DELEGATE_PROPERTY, RECORDING.toString());
        try {
            IPermissionHandler handler =
                    handlers.getAvailablePermissionHandlerFactories()
                            .get(ErisBridgeHandler.ID)
                            .create(all);
            return new Wrapped(handler, nodes);
        } finally {
            if (previous == null) {
                System.clearProperty(ErisBridgeHandler.DELEGATE_PROPERTY);
            } else {
                System.setProperty(ErisBridgeHandler.DELEGATE_PROPERTY, previous);
            }
        }
    }

    private static PermissionNode<Boolean> bool(
            String name, PermissionNode.PermissionResolver<Boolean> resolver) {
        return new PermissionNode<>("eristest", "e4." + name, PermissionTypes.BOOLEAN, resolver);
    }

    private static PermissionsBridge permissions() {
        return PermissionService.permissions();
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    @SuppressWarnings("removal")
    private static ServerPlayer join(GameTestHelper helper) {
        return helper.makeMockServerPlayerInLevel();
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        server(helper).getPlayerList().remove(player);
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static PermissionProvider only(String node, UUID who, Tri answer) {
        return (subject, asked) ->
                asked.equals(node) && (who == null || who.equals(subject)) ? answer : Tri.UNDEFINED;
    }

    private static void cleanUp(String... names) {
        for (String name : names) {
            permissions().unregisterNode(PREFIX + name);
        }
    }

    // ---- E.4 -----------------------------------------------------------------------------------

    /** A query during login, before Eris tracks the player: the caller's object decides. */
    @GameTest(template = "empty")
    public static void queryDuringLoginUsesTheCallersPlayer(GameTestHelper helper) {
        Recording[] delegate = new Recording[1];
        PermissionNode<Boolean> node = bool("login", (p, uuid, context) -> p != null);
        Wrapped wrapped = wrap(nodes -> delegate[0] = new Recording(nodes), List.of(), node);
        AtomicReference<Boolean> seen = new AtomicReference<>();
        Consumer<PlayerEvent.PlayerLoggedInEvent> listener =
                event ->
                        seen.set(
                                wrapped.handler()
                                        .getPermission(
                                                (ServerPlayer) event.getEntity(),
                                                node,
                                                NO_CONTEXT));
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, listener);
        ServerPlayer player = null;
        try {
            player = join(helper);
            require(helper, Boolean.TRUE.equals(seen.get()), "during login: " + seen.get());
            require(helper, delegate[0].calls == 1, "delegate calls " + delegate[0].calls);
            require(helper, delegate[0].player == player, "not the caller's player");
            require(helper, delegate[0].context == NO_CONTEXT, "not the caller's context");
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
            if (player != null) {
                leave(helper, player);
            }
            cleanUp("login");
        }
        helper.succeed();
    }

    /**
     * A command node with no opinion answers {@code false} as the default handler does, also for an
     * operator; an entry on the Paper name is an opinion.
     */
    @GameTest(template = "empty")
    public static void commandNodeWithoutAnOpinionIsTheDelegatesAnswer(GameTestHelper helper) {
        Wrapped wrapped = wrap(DefaultPermissionHandler::new, List.of());
        PermissionNode<Boolean> gamemode = wrapped.node("command.gamemode");
        ServerPlayer player = join(helper);
        Subscription grant = null;
        try {
            server(helper).getPlayerList().op(player.getGameProfile());
            require(
                    helper,
                    !wrapped.handler().getPermission(player, gamemode, NO_CONTEXT),
                    "the default handler says false, also to an operator");
            require(
                    helper,
                    !wrapped.handler().getOfflinePermission(player.getUUID(), gamemode, NO_CONTEXT),
                    "offline too");
            grant =
                    permissions()
                            .addProvider(
                                    ProviderKind.PLUGIN,
                                    only("minecraft.command.gamemode", null, Tri.TRUE));
            require(
                    helper,
                    wrapped.handler().getPermission(player, gamemode, NO_CONTEXT),
                    "a grant on the Paper name");
        } finally {
            if (grant != null) {
                grant.close();
            }
            server(helper).getPlayerList().deop(player.getGameProfile());
            leave(helper, player);
        }
        helper.succeed();
    }

    /** A fake player with its owner's UUID gets none of the owner's grants. */
    @GameTest(template = "empty")
    public static void fakePlayerGoesToTheDelegate(GameTestHelper helper) {
        PermissionNode<Boolean> mod = bool("fake", (p, uuid, context) -> false);
        String plugin = PREFIX + "fakeplugin";
        permissions()
                .registerNode(
                        new PermissionNodeSpec(
                                plugin, "", PermissionDefault.FALSE, ProviderKind.PLUGIN));
        Recording[] delegate = new Recording[1];
        Wrapped wrapped = wrap(nodes -> delegate[0] = new Recording(nodes), List.of(), mod);
        ServerPlayer owner = join(helper);
        ServerPlayer machine =
                FakePlayerFactory.get(
                        helper.getLevel(), new GameProfile(owner.getUUID(), "[eristest]"));
        try (Subscription wildcard =
                permissions()
                        .addProvider(
                                ProviderKind.PLUGIN,
                                (subject, asked) ->
                                        subject.equals(owner.getUUID()) && asked.startsWith(PREFIX)
                                                ? Tri.TRUE
                                                : Tri.UNDEFINED)) {
            for (PermissionNode<Boolean> node : List.of(mod, wrapped.node(plugin))) {
                require(
                        helper,
                        wrapped.handler().getPermission(owner, node, NO_CONTEXT),
                        "the owner is granted " + node.getNodeName());
                delegate[0].calls = 0;
                require(
                        helper,
                        !wrapped.handler().getPermission(machine, node, NO_CONTEXT),
                        "a machine gained " + node.getNodeName());
                require(
                        helper,
                        delegate[0].calls == 1 && delegate[0].player == machine,
                        "the delegate was not asked about the machine");
            }
        } finally {
            leave(helper, owner);
            cleanUp("fake", "fakeplugin");
        }
        helper.succeed();
    }

    /** Typed nodes and boolean nodes with a context pass through with the original arguments. */
    @GameTest(template = "empty")
    public static void otherNodesPassThroughUntouched(GameTestHelper helper) {
        PermissionDynamicContextKey<Integer> key =
                new PermissionDynamicContextKey<>(Integer.class, "eristest", Object::toString);
        PermissionNode<Integer> number =
                new PermissionNode<>(
                        "eristest",
                        "e4.number",
                        PermissionTypes.INTEGER,
                        (p, uuid, context) -> 1000);
        PermissionNode<String> text =
                new PermissionNode<>(
                        "eristest",
                        "e4.text",
                        PermissionTypes.STRING,
                        (p, uuid, context) -> new String("untouched"));
        PermissionNode<Boolean> contextual =
                new PermissionNode<>(
                        "eristest",
                        "e4.contextual",
                        PermissionTypes.BOOLEAN,
                        (p, uuid, context) -> context.length == 1,
                        key);
        Recording[] delegate = new Recording[1];
        Wrapped wrapped =
                wrap(
                        nodes -> delegate[0] = new Recording(nodes),
                        List.of(),
                        number,
                        text,
                        contextual);
        ServerPlayer player = join(helper);
        PermissionDynamicContext<?>[] context = {key.createContext(7)};
        try (Subscription everything =
                permissions().addProvider(ProviderKind.PLUGIN, (subject, node) -> Tri.FALSE)) {
            for (PermissionNode<?> node : List.of(number, text, contextual)) {
                delegate[0].calls = 0;
                Object value = wrapped.handler().getPermission(player, node, context);
                require(
                        helper,
                        delegate[0].calls == 1
                                && delegate[0].player == player
                                && delegate[0].context == context
                                && delegate[0].result == value,
                        "not passed through: " + node.getNodeName());
            }
        } finally {
            leave(helper, player);
            cleanUp("number", "text", "contextual");
        }
        helper.succeed();
    }

    /** {@code contains} must not walk the nodes, and the view is one object per handler. */
    @GameTest(template = "empty")
    public static void registeredNodesLookupDoesNotIterate(GameTestHelper helper) {
        PermissionNode<Boolean> node = bool("contains", (p, uuid, context) -> false);
        Wrapped wrapped =
                wrap(
                        nodes ->
                                new Recording(nodes) {
                                    private Set<PermissionNode<?>> sealed;

                                    @Override
                                    public Set<PermissionNode<?>> getRegisteredNodes() {
                                        if (sealed == null) {
                                            sealed = uniterable(super.getRegisteredNodes());
                                        }
                                        return sealed;
                                    }
                                },
                        List.of(),
                        node);
        try {
            Set<PermissionNode<?>> view = wrapped.handler().getRegisteredNodes();
            require(helper, view.contains(node), "a registered node");
            require(
                    helper,
                    !view.contains(bool("absent", (p, uuid, context) -> false)),
                    "an unregistered node");
            require(helper, view == wrapped.handler().getRegisteredNodes(), "a view per query");
        } finally {
            cleanUp("contains");
        }
        helper.succeed();
    }

    private static Set<PermissionNode<?>> uniterable(Set<PermissionNode<?>> nodes) {
        return new AbstractSet<>() {
            @Override
            public boolean contains(Object o) {
                return nodes.contains(o);
            }

            @Override
            public Iterator<PermissionNode<?>> iterator() {
                throw new AssertionError("the registered nodes were walked");
            }

            @Override
            public int size() {
                return nodes.size();
            }
        };
    }

    /**
     * A plugin node registered after the gather is in the view; the delegate never received it, so
     * silence is the node's own default and the delegate is not asked.
     */
    @GameTest(template = "empty")
    public static void lateNodeIsNotPassedToTheDelegate(GameTestHelper helper) {
        Recording[] delegate = new Recording[1];
        Wrapped wrapped = wrap(nodes -> delegate[0] = new Recording(nodes), List.of());
        String late = PREFIX + "late";
        ServerPlayer player = join(helper);
        try {
            permissions()
                    .registerNode(
                            new PermissionNodeSpec(
                                    late, "", PermissionDefault.TRUE, ProviderKind.PLUGIN));
            Set<PermissionNode<?>> view = wrapped.handler().getRegisteredNodes();
            @SuppressWarnings("unchecked")
            PermissionNode<Boolean> node =
                    (PermissionNode<Boolean>)
                            new HashSet<>(view)
                                    .stream()
                                            .filter(n -> n.getNodeName().equals(late))
                                            .findFirst()
                                            .orElseThrow();
            require(helper, view.contains(node), "contains the late node");
            require(
                    helper,
                    wrapped.handler().getPermission(player, node, NO_CONTEXT),
                    "plugin default TRUE");
            require(
                    helper,
                    wrapped.handler().getOfflinePermission(UUID.randomUUID(), node, NO_CONTEXT),
                    "plugin default TRUE, offline");
            require(helper, delegate[0].calls == 0, "the delegate was asked about a late node");
        } finally {
            leave(helper, player);
            cleanUp("late");
        }
        helper.succeed();
    }

    /**
     * Cost of one query as {@code PermissionAPI} makes it, over a node set the size of a large
     * pack. The query figures are logged; only {@code contains} is asserted against the default
     * handler's. The allocation gate of a silent query is {@link PermissionAllocationGameTests}.
     */
    @GameTest(template = "empty", timeoutTicks = 1200)
    public static void queryCostWithALargeNodeSet(GameTestHelper helper) {
        List<PermissionNode<?>> many = new ArrayList<>();
        for (int i = 0; i < 5000; i++) {
            many.add(bool("bulk." + i, (p, uuid, context) -> false));
        }
        PermissionNode<Boolean> mod = bool("cost", (p, uuid, context) -> false);
        String pluginName = PREFIX + "costplugin";
        permissions()
                .registerNode(
                        new PermissionNodeSpec(
                                pluginName, "", PermissionDefault.OP, ProviderKind.PLUGIN));
        Wrapped wrapped = wrap(DefaultPermissionHandler::new, many, mod);
        PermissionNode<Boolean> pluginNode = wrapped.node(pluginName);
        McPermissions service = (McPermissions) permissions();
        IPermissionHandler handler = wrapped.handler();
        IPermissionHandler official = new DefaultPermissionHandler(many);
        PermissionNode<?> last = many.get(many.size() - 1);
        PermissionNode<Boolean> command = wrapped.node("command.gamemode");
        ServerPlayer player = join(helper);
        try (Subscription plugin =
                        permissions().addProvider(ProviderKind.PLUGIN, (s, n) -> Tri.UNDEFINED);
                Subscription other =
                        permissions().addProvider(ProviderKind.MOD, (s, n) -> Tri.UNDEFINED)) {
            double[] containsOfficial =
                    measure(20_000, () -> official.getRegisteredNodes().contains(last));
            double[] contains = measure(20_000, () -> handler.getRegisteredNodes().contains(last));
            double[] modQuery =
                    measure(1_000_000, () -> handler.getPermission(player, mod, NO_CONTEXT));
            double[] commandQuery =
                    measure(1_000_000, () -> handler.getPermission(player, command, NO_CONTEXT));
            double[] pluginQuery =
                    measure(1_000_000, () -> handler.getPermission(player, pluginNode, NO_CONTEXT));
            UUID id = player.getUUID();
            double[] gateAnswer =
                    measure(1_000_000, () -> service.commandAnswer(id, "command.gamemode"));
            double[] gateName = measure(1_000_000, () -> service.check(id, "command.gamemode"));
            System.getLogger("eris-test")
                    .log(
                            System.Logger.Level.INFO,
                            "perm query cost, nodes={0}: contains default {1} ns {2} B; contains"
                                    + " eris:bridge {3} ns {4} B; mod node {5} ns {6} B; command"
                                    + " node {7} ns {8} B; plugin node {9} ns {10} B; gate"
                                    + " answer {11} ns {12} B; check(command.x) {13} ns {14} B",
                            handler.getRegisteredNodes().size(),
                            containsOfficial[0],
                            containsOfficial[1],
                            contains[0],
                            contains[1],
                            modQuery[0],
                            modQuery[1],
                            commandQuery[0],
                            commandQuery[1],
                            pluginQuery[0],
                            pluginQuery[1],
                            gateAnswer[0],
                            gateAnswer[1],
                            gateName[0],
                            gateName[1]);
            require(helper, contains[1] <= containsOfficial[1] + 1, "contains " + contains[1]);
        } finally {
            leave(helper, player);
            cleanUp("cost", "costplugin");
        }
        helper.succeed();
    }

    /** Nanoseconds and bytes per call, after as many calls to warm up. */
    private static double[] measure(int iterations, Supplier<Object> query) {
        com.sun.management.ThreadMXBean threads =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().threadId();
        int sink = 0;
        for (int i = 0; i < iterations; i++) {
            sink += System.identityHashCode(query.get());
        }
        long bytes = threads.getThreadAllocatedBytes(thread);
        long start = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            sink += System.identityHashCode(query.get());
        }
        long elapsed = System.nanoTime() - start;
        bytes = threads.getThreadAllocatedBytes(thread) - bytes;
        if (sink == 1 && elapsed < 0) {
            throw new AssertionError(); // keeps the loop alive
        }
        return new double[] {(double) elapsed / iterations, (double) bytes / iterations};
    }

    // ---- D.9 -----------------------------------------------------------------------------------

    /** An answer on the Paper name alone is seen by {@code hasPermission} of the gate name. */
    @GameTest(template = "empty")
    public static void gateNameSeesThePaperName(GameTestHelper helper) {
        PermissionsBridge permissions = permissions();
        ServerPlayer player = join(helper);
        UUID id = player.getUUID();
        try {
            require(
                    helper,
                    permissions.check(id, "command.gamemode") == Tri.FALSE,
                    "default, not op");
            try (Subscription grant =
                    permissions.addProvider(
                            ProviderKind.PLUGIN,
                            only("minecraft.command.gamemode", id, Tri.TRUE))) {
                require(helper, permissions.check(id, "command.gamemode") == Tri.TRUE, "grant");
                require(
                        helper,
                        permissions.check(id, "Command.GameMode") == Tri.TRUE,
                        "mixed case");
                require(
                        helper,
                        permissions.check(id, "minecraft.command.gamemode") == Tri.TRUE,
                        "the Paper name");
                require(
                        helper,
                        permissions.checkExplicit(id, "command.gamemode") == Tri.UNDEFINED,
                        "checkExplicit stays about the literal name");
            }
            server(helper).getPlayerList().op(player.getGameProfile());
            require(helper, permissions.check(id, "command.gamemode") == Tri.TRUE, "default, op");
            try (Subscription deny =
                    permissions.addProvider(
                            ProviderKind.PLUGIN,
                            only("minecraft.command.gamemode", id, Tri.FALSE))) {
                require(helper, permissions.check(id, "command.gamemode") == Tri.FALSE, "denial");
            }
            // tell is an alias of msg.
            try (Subscription alias =
                    permissions.addProvider(
                            ProviderKind.PLUGIN, only("minecraft.command.msg", id, Tri.FALSE))) {
                require(helper, permissions.check(id, "command.tell") == Tri.FALSE, "alias");
            }
            // The plugin on either name beats the mod on the other.
            try (Subscription mod =
                            permissions.addProvider(
                                    ProviderKind.MOD, only("command.gamemode", id, Tri.TRUE));
                    Subscription plugin =
                            permissions.addProvider(
                                    ProviderKind.PLUGIN,
                                    only("minecraft.command.gamemode", id, Tri.FALSE))) {
                require(
                        helper,
                        permissions.check(id, "command.gamemode") == Tri.FALSE,
                        "Paper name");
            }
            try (Subscription mod =
                            permissions.addProvider(
                                    ProviderKind.MOD,
                                    only("minecraft.command.gamemode", id, Tri.FALSE));
                    Subscription plugin =
                            permissions.addProvider(
                                    ProviderKind.PLUGIN, only("command.gamemode", id, Tri.TRUE))) {
                require(helper, permissions.check(id, "command.gamemode") == Tri.TRUE, "gate name");
            }
        } finally {
            server(helper).getPlayerList().deop(player.getGameProfile());
            leave(helper, player);
        }
        helper.succeed();
    }

    /** Only the gate name of a real root command has a second name. */
    @GameTest(template = "empty")
    public static void otherCommandNamesAskOneName(GameTestHelper helper) {
        PermissionsBridge permissions = permissions();
        UUID id = UUID.randomUUID();
        Set<String> asked = new HashSet<>();
        McPermissions service = (McPermissions) permissions;
        permissions.check(id, "command.gamemode");
        int cached = service.cachedPaperNames();
        try (Subscription recorder =
                permissions.addProvider(
                        ProviderKind.PLUGIN,
                        (subject, node) -> {
                            if (subject.equals(id)) {
                                asked.add(node);
                            }
                            return Tri.UNDEFINED;
                        })) {
            for (String node :
                    List.of(
                            "command.gamemode.gamemode",
                            "command.eristestnope",
                            "command.a:gamemode")) {
                asked.clear();
                permissions.check(id, node);
                require(helper, asked.equals(Set.of(node)), node + " asked " + asked);
            }
            asked.clear();
            permissions.check(id, "command.gamemode");
            require(
                    helper,
                    asked.equals(Set.of("command.gamemode", "minecraft.command.gamemode")),
                    "command.gamemode asked " + asked);
        }
        require(helper, service.cachedPaperNames() == cached, "made-up names were cached");
        helper.succeed();
    }
}
