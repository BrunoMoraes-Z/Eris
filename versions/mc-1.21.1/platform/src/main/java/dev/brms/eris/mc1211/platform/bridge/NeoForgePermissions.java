// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.PermissionDefault;
import dev.brms.eris.bridge.PermissionDefaults;
import dev.brms.eris.bridge.PermissionNodeSpec;
import dev.brms.eris.bridge.PermissionProvider;
import dev.brms.eris.bridge.ProviderKind;
import dev.brms.eris.bridge.Tri;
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
        event.addNodes(node);
        neoToPlugin.put(neoName, pluginNode);
        pluginToNeo.put(pluginNode.toLowerCase(Locale.ROOT), neoName);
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
        if (current.source() != registered || current.size() != registered.size()) {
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

    private boolean defaultHandler() {
        ErisBridgeHandler active = activeWrapper();
        if (active != null) {
            return active.delegate() instanceof DefaultPermissionHandler;
        }
        return DefaultPermissionHandler.IDENTIFIER.equals(
                PermissionAPI.getActivePermissionHandler());
    }

    private Tri modAnswer(UUID subject, String node) {
        PermissionNode<Boolean> permissionNode = lookup(node);
        if (permissionNode == null || defaultHandler()) {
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
        if (value == null) {
            return Tri.UNDEFINED;
        }
        if (pluginToNeo.containsKey(node.toLowerCase(Locale.ROOT))) {
            // A PermissionAPI handler cannot say "no opinion": it returns the node's default
            // resolver value. For a node Eris registered, that value is not an answer (ADR-014,
            // Amendment A.1.1); only a different value is an explicit grant or denial.
            Boolean fallback = permissionNode.getDefaultResolver().resolve(player, subject);
            if (value.equals(fallback)) {
                return Tri.UNDEFINED;
            }
        }
        return Tri.of(value);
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
