// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.api.permission;

import dev.brms.eris.bridge.PermissionProvider;
import dev.brms.eris.bridge.Subscription;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Entry point for a mod that manages permissions (ADR-014, Amendment A.1.2). A mod registers a
 * {@link PermissionProvider}; Eris asks it for every permission question about mod commands, plugin
 * commands and plugin nodes, in the {@code MOD} family of the permission bridge. The provider
 * answers {@code Tri.TRUE} or {@code Tri.FALSE} when it has an opinion and {@code Tri.UNDEFINED}
 * otherwise; it must be thread-safe, must not throw and should be fast (it can be asked from any
 * thread).
 *
 * <p>The registry is static and independent of the server: register from your mod constructor or at
 * any later time. Registrations survive {@code /reload}. Nothing in Eris runs on behalf of a
 * registry that stays empty.
 *
 * <p>Stability: this class and the {@code dev.brms.eris.bridge} types it exposes keep their
 * signatures within a major version.
 */
public final class ErisPermissions {

    private static final ErisPermissions INSTANCE = new ErisPermissions();

    private final Object lock = new Object();
    private volatile List<PermissionProvider> providers = List.of();

    private ErisPermissions() {}

    /** The registry. */
    public static ErisPermissions get() {
        return INSTANCE;
    }

    /**
     * Registers a provider of the {@code MOD} family. Providers are asked in registration order and
     * the first defined answer wins. Safe from any thread. Closing the subscription removes it.
     */
    public Subscription addProvider(PermissionProvider provider) {
        Objects.requireNonNull(provider, "provider");
        synchronized (lock) {
            List<PermissionProvider> next = new ArrayList<>(providers);
            next.add(provider);
            providers = List.copyOf(next);
        }
        return () -> {
            synchronized (lock) {
                List<PermissionProvider> next = new ArrayList<>(providers);
                // Remove by identity, so equal lambdas registered twice are removed one at a time.
                for (int i = 0; i < next.size(); i++) {
                    if (next.get(i) == provider) {
                        next.remove(i);
                        break;
                    }
                }
                providers = List.copyOf(next);
            }
        };
    }

    /**
     * Tells Eris that the answers for {@code subject} changed. Eris keeps no answer cache today
     * (every question reaches the provider), so this is currently a no-op kept so that mods can
     * call it unconditionally if a cache is introduced later.
     */
    public void invalidate(java.util.UUID subject) {
        Objects.requireNonNull(subject, "subject");
    }

    /**
     * A snapshot of the registered providers, for the Eris platform. Mods have no use for it. One
     * volatile read; the list is immutable and never {@code null}.
     */
    public List<PermissionProvider> providers() {
        return providers;
    }
}
