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
 * The optional {@code eris:bridge} permission handler (ADR-014 point 6). It wraps another handler
 * and routes the boolean nodes Eris registered for plugins through the whole bridge chain (plugin
 * providers, mod providers, defaults), so a mod that asks {@code PermissionAPI} about a plugin node
 * sees what the plugin permission manager decided. Every other node goes to the wrapped handler
 * untouched.
 *
 * <p>Amendment (ADR-014, spark): the plain boolean nodes that mods registered (spark's {@code
 * spark.profiler} is the first real one) take the same road (plugin, then mod, then default), so a
 * plugin permission manager that grants {@code spark.*} reaches a mod that asks {@code
 * PermissionAPI} directly. When nobody has an opinion the node's own default resolver decides,
 * exactly as without the handler (op level 4 for spark).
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

    ErisBridgeHandler(
            IPermissionHandler delegate, McPermissions permissions, NeoForgePermissions nodes) {
        this.delegate = delegate;
        this.permissions = permissions;
        this.nodes = nodes;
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
        return nodes.withLateNodes(delegate.getRegisteredNodes());
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T getPermission(
            ServerPlayer player, PermissionNode<T> node, PermissionDynamicContext<?>... context) {
        String pluginNode = nodes.pluginNodeOf(node);
        if (pluginNode != null) {
            return (T)
                    Boolean.valueOf(permissions.check(player.getUUID(), pluginNode).orElse(false));
        }
        String modNode = nodes.modNodeOf(node);
        if (modNode != null) {
            Tri answer = permissions.check(player.getUUID(), modNode);
            if (answer.isDefined()) {
                return (T) Boolean.valueOf(answer.orElse(false));
            }
        }
        return delegate.getPermission(player, node, context);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T getOfflinePermission(
            UUID player, PermissionNode<T> node, PermissionDynamicContext<?>... context) {
        String pluginNode = nodes.pluginNodeOf(node);
        if (pluginNode != null) {
            return (T) Boolean.valueOf(permissions.check(player, pluginNode).orElse(false));
        }
        String modNode = nodes.modNodeOf(node);
        if (modNode != null) {
            Tri answer = permissions.check(player, modNode);
            if (answer.isDefined()) {
                return (T) Boolean.valueOf(answer.orElse(false));
            }
        }
        return delegate.getOfflinePermission(player, node, context);
    }
}
