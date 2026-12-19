// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

/**
 * Port that starts a prepared server in the current JVM (ADR-002).
 *
 * <p>Each {@code versions/<mc>/boot} module provides one implementation, registered through {@code
 * META-INF/services/dev.brms.eris.bootstrap.core.ServerLauncher}. The bootstrap is version-agnostic
 * and finds it with {@link java.util.ServiceLoader}.
 */
public interface ServerLauncher {

    /** The Minecraft version this launcher can start, for example {@code 1.21.1}. */
    String minecraftVersion();

    /**
     * Starts the server in this JVM and this process. Returns when the server's main method
     * returns; the server may keep running on its own threads afterwards.
     *
     * @throws Exception if the server cannot be started
     */
    void launch(LaunchRequest request) throws Exception;
}
