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
@MainThread
public interface PermissionsBridge {

    /** Resolves {@code node} for {@code subject} (online or offline) through the owner's order. */
    Tri check(UUID subject, String node);

    /** Whether {@code subject} is an operator. */
    boolean isOp(UUID subject);

    /** Grants or revokes operator status. */
    void setOp(UUID subject, boolean op);

    /** Registers a node; replaces an earlier registration of the same name and owner. */
    void registerNode(PermissionNodeSpec spec);

    /** Removes a node registered with {@link #registerNode}. Unknown nodes are ignored. */
    void unregisterNode(String node);

    /** The registered node, if any. */
    Optional<PermissionNodeSpec> node(String node);

    /** A snapshot of every registered node. */
    Collection<PermissionNodeSpec> nodes();

    /**
     * Adds a provider of the given family (for example a LuckPerms or Vault provider, or a mod side
     * adapter). The subscription removes it.
     */
    Subscription addProvider(ProviderKind kind, PermissionProvider provider);

    /** Drops cached answers for {@code subject}, for example after an attachment change. */
    void invalidate(UUID subject);
}
