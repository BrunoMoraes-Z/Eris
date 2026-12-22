// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.Tri;
import java.util.Set;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.server.permission.handler.DefaultPermissionHandler;
import net.neoforged.neoforge.server.permission.handler.IPermissionHandler;
import net.neoforged.neoforge.server.permission.nodes.PermissionDynamicContext;
import net.neoforged.neoforge.server.permission.nodes.PermissionNode;

/**
 * The optional {@code eris:bridge} permission handler (ADR-014 point 6, Amendment E.4). It wraps
 * another handler. For a plain boolean node, one Eris registered for a plugin or a command, or one
 * a mod registered (spark's {@code spark.profiler}, Amendment B), an explicit answer of the plugin
 * or mod providers wins, so a mod that asks {@code PermissionAPI} sees what the plugin permission
 * manager decided. When nobody has an opinion the wrapped handler answers, with the caller's own
 * player and contexts, exactly as without this handler. No default is computed here: the player
 * Eris tracks is unknown during login and for fake players.
 *
 * <p>Fake players, typed nodes and nodes with a dynamic context go to the wrapped handler
 * untouched: a machine often carries its owner's UUID and must not gain the owner's permissions.
 *
 * <p>It is never selected by default: the operator sets {@code permissionHandler = "eris:bridge"}
 * in {@code neoforge-server.toml}. The handler it wraps is the one named by the system property
 * {@value #DELEGATE_PROPERTY} (default {@code neoforge:default_handler}); the config value itself
 * cannot name it because it already names this handler.
 */
final class ErisBridgeHandler implements IPermissionHandler {

    /** The handler id the operator selects. */
    static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("eris", "bridge");

    /** System property naming the wrapped handler. */
    static final String DELEGATE_PROPERTY = "eris.permission.delegate";

    private final IPermissionHandler delegate;
    private final McPermissions permissions;
    private final NeoForgePermissions nodes;
    // One view per handler: PermissionAPI asks for it on every query.
    private final Set<PermissionNode<?>> registered;

    ErisBridgeHandler(
            IPermissionHandler delegate, McPermissions permissions, NeoForgePermissions nodes) {
        this.delegate = delegate;
        this.permissions = permissions;
        this.nodes = nodes;
        this.registered = nodes.withLateNodes(delegate);
    }

    /** The id of the handler to wrap; never {@link #ID} itself. */
    static ResourceLocation delegateId() {
        String configured = System.getProperty(DELEGATE_PROPERTY);
        ResourceLocation id =
                configured == null ? null : ResourceLocation.tryParse(configured.trim());
        return id == null || id.equals(ID) ? DefaultPermissionHandler.IDENTIFIER : id;
    }

    IPermissionHandler delegate() {
        return delegate;
    }

    @Override
    public ResourceLocation getIdentifier() {
        return ID;
    }

    @Override
    public Set<PermissionNode<?>> getRegisteredNodes() {
        return registered;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T getPermission(
            ServerPlayer player, PermissionNode<T> node, PermissionDynamicContext<?>... context) {
        if (!player.isFakePlayer()) {
            Tri answer = explicit(player.getUUID(), node);
            if (answer.isDefined()) {
                return (T) Boolean.valueOf(answer == Tri.TRUE);
            }
        }
        if (unknownToDelegate(node)) {
            return node.getDefaultResolver().resolve(player, player.getUUID(), context);
        }
        return delegate.getPermission(player, node, context);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T getOfflinePermission(
            UUID player, PermissionNode<T> node, PermissionDynamicContext<?>... context) {
        Tri answer = explicit(player, node);
        if (answer.isDefined()) {
            return (T) Boolean.valueOf(answer == Tri.TRUE);
        }
        if (unknownToDelegate(node)) {
            return node.getDefaultResolver().resolve(null, player, context);
        }
        return delegate.getOfflinePermission(player, node, context);
    }

    /** What the providers say; {@code UNDEFINED} for silence and for every other kind of node. */
    private Tri explicit(UUID subject, PermissionNode<?> node) {
        String name = nodes.pluginNodeOf(node);
        if (name == null) {
            name = nodes.modNodeOf(node);
        }
        // Both names of a root command gate; any other name is asked as it is.
        return name == null ? Tri.UNDEFINED : permissions.commandAnswer(subject, name);
    }

    /**
     * A plugin node registered after the gather: the wrapped handler was never given it and may
     * fail on it, so silence there is the node's own default.
     */
    private boolean unknownToDelegate(PermissionNode<?> node) {
        return nodes.isLate(node) && !delegate.getRegisteredNodes().contains(node);
    }
}
