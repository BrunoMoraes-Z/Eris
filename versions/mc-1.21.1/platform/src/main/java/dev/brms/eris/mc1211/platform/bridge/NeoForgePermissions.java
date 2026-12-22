// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.PermissionDefault;
import dev.brms.eris.bridge.PermissionDefaults;
import dev.brms.eris.bridge.PermissionNodeSpec;
import dev.brms.eris.bridge.PermissionProvider;
import dev.brms.eris.bridge.ProviderKind;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.mc1211.platform.command.ErisRootNode;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.server.permission.PermissionAPI;
import net.neoforged.neoforge.server.permission.events.PermissionGatherEvent;
import net.neoforged.neoforge.server.permission.handler.DefaultPermissionHandler;
import net.neoforged.neoforge.server.permission.handler.IPermissionHandler;
import net.neoforged.neoforge.server.permission.handler.IPermissionHandlerFactory;
import net.neoforged.neoforge.server.permission.nodes.PermissionNode;
import net.neoforged.neoforge.server.permission.nodes.PermissionTypes;

/**
 * The NeoForge {@code PermissionAPI} side of the bridge (ADR-014 points 2, 4, 5 and 6). It is
 * installed always (one code path, ARCHITECTURE section 4): without plugins it only mirrors the
 * mods' boolean nodes into the registry and offers the unselected {@code eris:bridge} factory, and
 * changes no answer.
 *
 * <ul>
 *   <li>{@link #onNodes}: at {@code PermissionGatherEvent.Nodes} (LOWEST, so every mod's nodes are
 *       visible) it mirrors the mods' boolean nodes into the bridge registry as MOD-owned and adds
 *       a boolean {@code PermissionNode} for every plugin-owned node. Plugins start at {@code
 *       ServerAboutToStartEvent}, before this event, so nodes registered by then are covered.
 *   <li>{@link #mod()}: MOD provider over the active handler, for boolean nodes without dynamic
 *       context. The default handler only answers the node's default resolver, which is not an
 *       explicit answer, so it yields no answer here and lets plugin providers decide (the node
 *       default is applied by {@link #defaults()}).
 *   <li>{@link #onHandlers}: offers the {@code eris:bridge} handler factory. It is only used when
 *       the operator selects it in {@code neoforge-server.toml}; nothing is selected by default.
 * </ul>
 *
 * <p>Loops are impossible by construction: the default resolver of a plugin node reads only {@link
 * PermissionDefaults#answer}, and {@link #mod()} never calls the {@code eris:bridge} wrapper (it
 * asks the wrapped handler).
 */
final class NeoForgePermissions {

    private final McPermissions permissions;
    private final System.Logger logger;
    private final Map<String, String> neoToPlugin = new ConcurrentHashMap<>();
    private final Map<String, String> pluginToNeo = new ConcurrentHashMap<>();
    private final java.util.function.Consumer<PermissionGatherEvent.Nodes> nodesListener =
            this::onNodes;
    private final java.util.function.Consumer<PermissionGatherEvent.Handler> handlerListener =
            this::onHandlers;

    private volatile ErisBridgeHandler wrapper;
    private volatile Index index = new Index(null, -1, Map.of());

    private record Index(
            Collection<?> source, int size, Map<String, PermissionNode<Boolean>> byName) {}

    NeoForgePermissions(McPermissions permissions, System.Logger logger) {
        this.permissions = permissions;
        this.logger = logger;
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, nodesListener);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, handlerListener);
        permissions.onLateNode(this::onLateNode);
    }

    void close() {
        NeoForge.EVENT_BUS.unregister(nodesListener);
        NeoForge.EVENT_BUS.unregister(handlerListener);
        wrapper = null;
    }

    // ---- gather events ---------------------------------------------------------------------

    void onNodes(PermissionGatherEvent.Nodes event) {
        try {
            Set<String> existing = new HashSet<>();
            for (PermissionNode<?> node : event.getNodes()) {
                String name = node.getNodeName();
                existing.add(name);
                mirrorModNode(node);
            }
            for (PermissionNodeSpec spec : permissions.nodes()) {
                if (spec.owner() == ProviderKind.PLUGIN) {
                    addPluginNode(event, existing, spec);
                }
            }
            addCommandNodes(event, existing);
            gathered = true;
        } catch (Exception | LinkageError t) {
            // Never break the initialisation of PermissionAPI for every other mod.
            logger.log(System.Logger.Level.ERROR, "Eris could not register plugin permissions", t);
        }
    }

    private void mirrorModNode(PermissionNode<?> node) {
        String name = node.getNodeName();
        PermissionNodeSpec known = permissions.node(name).orElse(null);
        if (known != null && known.owner() == ProviderKind.PLUGIN) {
            // A mod registered it first: its registration wins and the node is MOD-owned.
            logger.log(
                    System.Logger.Level.WARNING,
                    "Plugin permission {0} is also a mod permission node; the mod owns it",
                    name);
            permissions.registerNode(
                    new PermissionNodeSpec(
                            name, known.description(), known.defaultValue(), ProviderKind.MOD));
        } else if (known == null
                && PermissionTypes.BOOLEAN.equals(node.getType())
                && node.getDynamics().length == 0) {
            String description =
                    node.getDescription() == null ? "" : node.getDescription().getString();
            permissions.registerNode(
                    new PermissionNodeSpec(
                            name, description, PermissionDefault.FALSE, ProviderKind.MOD));
        }
    }

    /** The permission node of a command that no handler decided: nobody is granted by default. */
    private static final net.neoforged.neoforge.server.permission.nodes.PermissionNode
                            .PermissionResolver<
                    Boolean>
            NO_DEFAULT = (player, uuid, context) -> false;

    /**
     * Mirrors the {@code command.<path>} nodes of the dispatcher (ADR-014, Amendment A.3) into the
     * bridge registry (MOD-owned) and into {@code PermissionAPI} as boolean nodes, so a permission
     * handler mod can manage them. The value a handler returns equal to {@link #NO_DEFAULT} counts
     * as "no opinion" (see {@link #modAnswer}), so a handler can grant a command but its default
     * {@code false} never denies one; a denial comes from the public provider API. The substituted
     * dispatcher is required; with the kill switch off there is nothing to mirror.
     */
    private void addCommandNodes(PermissionGatherEvent.Nodes event, Set<String> existing) {
        if (!(permissions.server().getCommands().getDispatcher().getRoot()
                instanceof ErisRootNode root)) {
            return;
        }
        java.util.List<PermissionNodeSpec> specs = new java.util.ArrayList<>();
        for (String name : root.origins().permissionNodes()) {
            PermissionNames.Split split = PermissionNames.toNeoForge(name).orElse(null);
            if (split == null || !split.joined().equals(name) || !existing.add(name)) {
                continue; // not representable, or a mod already owns a node with this name
            }
            try {
                PermissionNode<Boolean> node =
                        new PermissionNode<>(
                                split.modId(),
                                split.nodeName(),
                                PermissionTypes.BOOLEAN,
                                NO_DEFAULT);
                event.addNodes(node);
            } catch (IllegalArgumentException e) {
                logger.log(System.Logger.Level.DEBUG, "Command node {0} cannot be mirrored", name);
                continue;
            }
            neoToPlugin.put(name, name);
            pluginToNeo.put(name, name);
            specs.add(
                    new PermissionNodeSpec(
                            name, "Use of a command", PermissionDefault.OP, ProviderKind.MOD));
        }
        permissions.registerNodes(specs);
    }

    private void addPluginNode(
            PermissionGatherEvent.Nodes event, Set<String> existing, PermissionNodeSpec spec) {
        PermissionNodeSpec current = permissions.node(spec.node()).orElse(null);
        if (current == null || current.owner() != ProviderKind.PLUGIN) {
            return; // taken over by a mod while mirroring
        }
        PermissionNames.Split split = PermissionNames.toNeoForge(spec.node()).orElse(null);
        if (split == null) {
            logger.log(
                    System.Logger.Level.DEBUG,
                    "Plugin permission {0} cannot be mirrored into PermissionAPI",
                    spec.node());
            return;
        }
        String neoName = split.joined();
        if (!existing.add(neoName)) {
            return;
        }
        String pluginNode = spec.node();
        PermissionNode<Boolean> node = newPluginNode(split, pluginNode, spec);
        event.addNodes(node);
        neoToPlugin.put(neoName, pluginNode);
        pluginToNeo.put(pluginNode.toLowerCase(Locale.ROOT), neoName);
    }

    private PermissionNode<Boolean> newPluginNode(
            PermissionNames.Split split, String pluginNode, PermissionNodeSpec spec) {
        PermissionNode<Boolean> node =
                new PermissionNode<>(
                        split.modId(),
                        split.nodeName(),
                        PermissionTypes.BOOLEAN,
                        (player, uuid, context) ->
                                PermissionDefaults.answer(
                                                permissions.node(pluginNode),
                                                permissions.isOp(uuid))
                                        .orElse(false));
        node.setInformation(Component.literal(pluginNode), Component.literal(spec.description()));
        return node;
    }

    private volatile boolean gathered;
    private final Set<PermissionNode<?>> lateNodes = ConcurrentHashMap.newKeySet();
    private final Set<String> lateNames = ConcurrentHashMap.newKeySet();

    /**
     * A plugin node registered after the gather (typically in {@code onEnable}). PermissionAPI
     * cannot add it (verified: its node set is final once the event ran), so it is kept here and
     * shown by the {@code eris:bridge} handler's live node view; MOD providers hear of it through
     * {@code PermissionProvider#onNodeRegistered}.
     */
    void onLateNode(PermissionNodeSpec spec) {
        if (!gathered || spec.owner() != ProviderKind.PLUGIN) {
            return;
        }
        PermissionNames.Split split = PermissionNames.toNeoForge(spec.node()).orElse(null);
        if (split == null || neoToPlugin.putIfAbsent(split.joined(), spec.node()) != null) {
            return;
        }
        pluginToNeo.put(spec.node().toLowerCase(Locale.ROOT), split.joined());
        lateNodes.add(newPluginNode(split, spec.node(), spec));
        lateNames.add(split.joined());
    }

    /** By name: hashing a node allocates, and the handler asks this on every silent query. */
    boolean isLate(PermissionNode<?> node) {
        return !lateNames.isEmpty() && lateNames.contains(node.getNodeName());
    }

    /**
     * The handler's view: the gathered nodes of {@code delegate} plus the late ones, live and
     * thread-safe. {@code PermissionAPI} calls {@code contains} on every query, so it is a lookup
     * in each set; {@code AbstractSet} would copy and walk every node.
     */
    Set<PermissionNode<?>> withLateNodes(IPermissionHandler delegate) {
        return new java.util.AbstractSet<>() {
            @Override
            public boolean contains(Object node) {
                return delegate.getRegisteredNodes().contains(node)
                        || node != null && !lateNodes.isEmpty() && lateNodes.contains(node);
            }

            @Override
            public java.util.Iterator<PermissionNode<?>> iterator() {
                java.util.List<PermissionNode<?>> all =
                        new java.util.ArrayList<>(delegate.getRegisteredNodes());
                all.addAll(lateNodes);
                return java.util.Collections.unmodifiableList(all).iterator();
            }

            @Override
            public int size() {
                return delegate.getRegisteredNodes().size() + lateNodes.size();
            }
        };
    }

    void onHandlers(PermissionGatherEvent.Handler event) {
        try {
            Map<ResourceLocation, IPermissionHandlerFactory> available =
                    event.getAvailablePermissionHandlerFactories();
            event.addPermissionHandler(
                    ErisBridgeHandler.ID, nodes -> createWrapper(available, nodes));
        } catch (Exception | LinkageError t) {
            logger.log(System.Logger.Level.ERROR, "Eris could not offer eris:bridge", t);
        }
    }

    private IPermissionHandler createWrapper(
            Map<ResourceLocation, IPermissionHandlerFactory> available,
            Collection<PermissionNode<?>> nodes) {
        IPermissionHandlerFactory factory = available.get(ErisBridgeHandler.delegateId());
        if (factory == null) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Delegate handler {0} of eris:bridge is unknown; using {1}",
                    ErisBridgeHandler.delegateId(),
                    DefaultPermissionHandler.IDENTIFIER);
            factory = available.get(DefaultPermissionHandler.IDENTIFIER);
        }
        ErisBridgeHandler created = new ErisBridgeHandler(factory.create(nodes), permissions, this);
        wrapper = created;
        return created;
    }

    /** The plugin node behind a NeoForge node of ours, or {@code null} for any other node. */
    String pluginNodeOf(PermissionNode<?> node) {
        return PermissionTypes.BOOLEAN.equals(node.getType())
                ? neoToPlugin.get(node.getNodeName())
                : null;
    }

    /**
     * The bridge name of a plain boolean node that a mod registered (MOD-owned in the registry and
     * not one of ours), or {@code null}. Those are the nodes {@code eris:bridge} answers through
     * the chain since the spark amendment.
     */
    String modNodeOf(PermissionNode<?> node) {
        if (!PermissionTypes.BOOLEAN.equals(node.getType()) || node.getDynamics().length != 0) {
            return null;
        }
        String name = node.getNodeName();
        if (neoToPlugin.containsKey(name)) {
            return null;
        }
        PermissionNodeSpec spec = permissions.spec(name);
        return spec != null && spec.owner() == ProviderKind.MOD ? name : null;
    }

    // ---- providers -------------------------------------------------------------------------

    /** The MOD provider over the active permission handler. */
    PermissionProvider mod() {
        return this::modAnswer;
    }

    /** The DEFAULT provider: the default resolver of a mod's own node. */
    PermissionProvider defaults() {
        return this::defaultAnswer;
    }

    /**
     * The wrapper, only while the server really runs {@code eris:bridge}: a factory that was
     * created but never selected (a test, another mod) must not change how nodes are answered.
     */
    private ErisBridgeHandler activeWrapper() {
        ErisBridgeHandler candidate = wrapper;
        return candidate != null
                        && ErisBridgeHandler.ID.equals(PermissionAPI.getActivePermissionHandler())
                ? candidate
                : null;
    }

    private Collection<PermissionNode<?>> registered() {
        ErisBridgeHandler active = activeWrapper();
        return active != null ? active.getRegisteredNodes() : PermissionAPI.getRegisteredNodes();
    }

    private PermissionNode<Boolean> lookup(String node) {
        Collection<PermissionNode<?>> registered = registered();
        if (registered.isEmpty()) {
            return null;
        }
        String key = node.toLowerCase(Locale.ROOT);
        Index current = index;
        // Keyed on the size only: a handler may hand out a fresh view of its nodes on every call,
        // and
        // the nodes are fixed once PermissionGatherEvent.Nodes ran; an identity check would rebuild
        // the
        // whole index (thousands of command nodes) on every canUse.
        if (current.size() != registered.size()) {
            Map<String, PermissionNode<Boolean>> byName = new HashMap<>();
            for (PermissionNode<?> candidate : registered) {
                if (PermissionTypes.BOOLEAN.equals(candidate.getType())
                        && candidate.getDynamics().length == 0) {
                    @SuppressWarnings("unchecked")
                    PermissionNode<Boolean> bool = (PermissionNode<Boolean>) candidate;
                    byName.put(candidate.getNodeName(), bool);
                }
            }
            current = new Index(registered, registered.size(), Map.copyOf(byName));
            index = current;
        }
        return current.byName().get(pluginToNeo.getOrDefault(key, key));
    }

    // 0 = not known yet, 1 = the default handler, 2 = another handler. The active handler is chosen
    // once when PermissionAPI initialises, so the answer is cached after the first success.
    private volatile int handlerKind;

    /** Whether a handler other than the default one is active (a mod manages permissions). */
    boolean customHandler() {
        int kind = handlerKind;
        if (kind == 0) {
            if (PermissionAPI.getActivePermissionHandler() == null) {
                return false; // PermissionAPI is not initialised yet (it is at ServerStarting)
            }
            kind = defaultHandler() ? 1 : 2;
            handlerKind = kind;
        }
        return kind == 2;
    }

    private boolean defaultHandler() {
        ErisBridgeHandler active = activeWrapper();
        if (active != null) {
            return active.delegate() instanceof DefaultPermissionHandler;
        }
        return DefaultPermissionHandler.IDENTIFIER.equals(
                PermissionAPI.getActivePermissionHandler());
    }

    private Tri modAnswer(UUID subject, String node) {
        if (!customHandler()) {
            return Tri.UNDEFINED; // the default handler only knows resolver defaults
        }
        PermissionNode<Boolean> permissionNode = lookup(node);
        if (permissionNode == null) {
            return Tri.UNDEFINED;
        }
        ServerPlayer player = permissions.onlinePlayer(subject);
        ErisBridgeHandler active = activeWrapper();
        Boolean value;
        if (active != null) {
            IPermissionHandler delegate = active.delegate();
            value =
                    player != null
                            ? delegate.getPermission(player, permissionNode)
                            : delegate.getOfflinePermission(subject, permissionNode);
        } else {
            value =
                    player != null
                            ? PermissionAPI.getPermission(player, permissionNode)
                            : PermissionAPI.getOfflinePermission(subject, permissionNode);
        }
        // See NodeAnswers.explicit: silence of a handler (the default value) is no opinion.
        return NodeAnswers.explicit(
                value, permissionNode.getDefaultResolver().resolve(player, subject));
    }

    private Tri defaultAnswer(UUID subject, String node) {
        if (pluginToNeo.containsKey(node.toLowerCase(Locale.ROOT))) {
            return Tri.UNDEFINED; // plugin nodes use the PermissionNodeSpec default
        }
        PermissionNode<Boolean> permissionNode = lookup(node);
        if (permissionNode == null) {
            return Tri.UNDEFINED;
        }
        Boolean value =
                permissionNode
                        .getDefaultResolver()
                        .resolve(permissions.onlinePlayer(subject), subject);
        return value == null ? Tri.UNDEFINED : Tri.of(value);
    }
}
