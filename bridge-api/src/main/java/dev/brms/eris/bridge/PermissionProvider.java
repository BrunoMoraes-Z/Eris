// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * One source of permission answers, queried by the bridge in the owner's order (ADR-014). A
 * provider answers only for what it knows and returns {@link Tri#UNDEFINED} otherwise; it never
 * throws for an unknown node. Implementations must be thread-safe: the bridge may call them from
 * any thread.
 */
@AnyThread
@FunctionalInterface
public interface PermissionProvider {

    /** The answer for {@code subject} (online or offline) on {@code node}. */
    Tri check(java.util.UUID subject, String node);

    /**
     * Called when a node is registered after the server's permission nodes were gathered, which is
     * the case for a plugin that registers one in {@code onEnable}: NeoForge's {@code
     * PermissionAPI} cannot gather again, so a provider that keeps its own node list (a MOD
     * provider such as a permission mod) learns of the node here. May be called from any thread;
     * the default does nothing. A provider must not throw.
     */
    default void onNodeRegistered(PermissionNodeSpec spec) {}
}
