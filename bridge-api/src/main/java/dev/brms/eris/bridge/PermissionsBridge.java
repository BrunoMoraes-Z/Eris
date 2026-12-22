// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

/**
 * The single authority for permission questions (ADR-014). Bukkit {@code hasPermission}, command
 * requirements and mod-side queries all end here. With no plugins the bridge is not installed and
 * the NeoForge {@code PermissionAPI} is untouched.
 *
 * <p>Node names are plain strings; mod-side typed nodes are bridged only when boolean. Unknown
 * nodes answer {@link Tri#UNDEFINED}, never throw.
 */
public interface PermissionsBridge {

    /**
     * Resolves {@code node} for {@code subject} (online or offline). The order is {@link
     * PermissionOrder#FOR_MOD_NODES} for a MOD-owned node and {@link
     * PermissionOrder#FOR_PLUGIN_NODES} otherwise, unregistered nodes included (see {@link
     * PermissionDefaults#orderFor}); several providers of one kind are asked in registration order.
     * DEFAULT is always last and never answers {@link Tri#UNDEFINED}, so the result of a node is
     * never UNDEFINED when DEFAULT is installed. An explicit FALSE from a PLUGIN or MOD provider
     * beats operator status.
     *
     * <p>Callable from any thread, because plugins call {@code hasPermission} off the main thread:
     * every {@link PermissionProvider} must therefore be thread-safe. Mutations stay on the main
     * thread, so the node registry and the provider lists must be safely published (copy-on-write
     * or immutable snapshots).
     */
    @AnyThread
    Tri check(UUID subject, String node);

    /**
     * Like {@link #check} but asks only the {@link ProviderKind#MOD} and {@link
     * ProviderKind#PLUGIN} providers, in the order of the node's owner, and never {@link
     * ProviderKind#DEFAULT}: the result is {@link Tri#UNDEFINED} when no provider has an opinion.
     * Callers that already have a real fallback (for example a vanilla permission level) use it so
     * that operator status and node defaults never stand in for an answer (ADR-014, Amendment A.3).
     */
    @AnyThread
    Tri checkExplicit(UUID subject, String node);

    /**
     * The first defined answer of the providers of one kind, in registration order; never consults
     * another kind. Allocates nothing when no provider of the kind has an opinion (ADR-014,
     * Amendment D.5).
     */
    @AnyThread
    Tri checkKind(ProviderKind kind, UUID subject, String node);

    /** Whether {@code subject} is an operator. */
    @AnyThread
    boolean isOp(UUID subject);

    /** Grants or revokes operator status. */
    @MainThread
    void setOp(UUID subject, boolean op);

    /** Registers a node; replaces an earlier registration of the same name and owner. */
    @MainThread
    void registerNode(PermissionNodeSpec spec);

    /** Removes a node registered with {@link #registerNode}. Unknown nodes are ignored. */
    @MainThread
    void unregisterNode(String node);

    /** The registered node, if any. */
    @AnyThread
    Optional<PermissionNodeSpec> node(String node);

    /** A snapshot of every registered node. */
    @AnyThread
    Collection<PermissionNodeSpec> nodes();

    /**
     * Adds a provider of the given family (for example a LuckPerms or Vault provider, or a mod side
     * adapter). The subscription removes it.
     */
    @MainThread
    Subscription addProvider(ProviderKind kind, PermissionProvider provider);

    /** Drops cached answers for {@code subject}, for example after an attachment change. */
    @MainThread
    void invalidate(UUID subject);
}
