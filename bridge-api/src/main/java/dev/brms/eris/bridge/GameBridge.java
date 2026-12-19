// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Entry point of the contract: the platform implements it, the plugin binding consumes it. */
public interface GameBridge {

    /** The server brand, for example {@code Eris}. */
    @AnyThread
    String serverName();

    /** The Minecraft version string, for example {@code 1.21.1}. */
    @AnyThread
    String minecraftVersion();

    /** The server version string, for example {@code 0.1.0}. */
    @AnyThread
    String serverVersion();

    /** A snapshot of the online players, in join order. */
    @MainThread
    List<PlayerBridge> onlinePlayers();

    /** Looks an online player up by UUID. */
    @MainThread
    Optional<PlayerBridge> player(UUID uuid);

    /** The console command sender. */
    @AnyThread
    CommandSenderBridge console();

    /** Command registration. */
    @AnyThread
    CommandBridge commands();

    /** The server tick. */
    @AnyThread
    TickSource ticks();

    /** Player lifecycle hooks. */
    @AnyThread
    PlayerHooks hooks();

    /**
     * Permission authority (ADR-014). Transitional default until the platform implements it, then
     * made abstract.
     */
    @AnyThread
    default PermissionsBridge permissions() {
        throw new UnsupportedOperationException("permissions are not implemented");
    }

    /** Players that may be offline. Transitional default, see {@link #permissions()}. */
    @AnyThread
    default OfflinePlayerDirectory offlinePlayers() {
        throw new UnsupportedOperationException("offline players are not implemented");
    }

    /** Game profiles. Transitional default, see {@link #permissions()}. */
    @AnyThread
    default ProfileBridge profiles() {
        throw new UnsupportedOperationException("profiles are not implemented");
    }

    /** Server facts. Transitional default, see {@link #permissions()}. */
    @AnyThread
    default ServerInfoBridge serverInfo() {
        throw new UnsupportedOperationException("server info is not implemented");
    }
}
