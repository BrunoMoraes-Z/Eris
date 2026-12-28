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

    /** The loaded worlds (ADR-009, ADR-015). */
    @AnyThread
    WorldDirectory worlds();

    /** Worlds a plugin creates and unloads (ADR-068). The default switches it off. */
    @AnyThread
    default WorldLifecycle worldLifecycle() {
        return WorldLifecycle.none();
    }

    /** World lifecycle hooks. */
    @AnyThread
    WorldHooks worldHooks();

    /** Entity hooks. */
    @AnyThread
    EntityHooks entityHooks();

    /** Permission authority (ADR-014). */
    @AnyThread
    PermissionsBridge permissions();

    /** Players that may be offline. */
    @AnyThread
    OfflinePlayerDirectory offlinePlayers();

    /** Game profiles. */
    @AnyThread
    ProfileBridge profiles();

    /** Server facts. */
    @AnyThread
    ServerInfoBridge serverInfo();

    /** Item and registry access (ADR-020). */
    @AnyThread
    ItemBridge items();

    /** Item and inventory hooks (ADR-020). */
    @AnyThread
    InventoryHooks inventoryHooks();

    /** Block registry facts, block-state text and block hooks (ADR-022). */
    @AnyThread
    BlockBridge blocks();

    /**
     * The Mojang-to-Spigot mapping file for the plugin remapper (ADR-017 Amendment A). Never
     * returns null and does no I/O: this accessor must not read the system property table, open a
     * socket or touch the disk. Only {@link MappingsProvider#reobfTiny()} may do that, and only
     * when it is called, so nothing is read or downloaded before a remap needs the file. The
     * default provides nothing, so a bridge without the channel (tests, other platforms) keeps
     * working.
     */
    @AnyThread
    default MappingsProvider mappings() {
        return java.util.Optional::empty;
    }

    /**
     * The plugin-messaging channel (ADR-037). The default never delivers anything, so a bridge
     * without a payload bridge (tests, other platforms) keeps compiling.
     */
    @AnyThread
    default PluginMessagingBridge pluginMessaging() {
        return PluginMessagingBridge.none();
    }

    /** Boss bars (ADR-053). */
    @AnyThread
    BossBars bossBars();

    /** Scoreboards (ADR-058). */
    @AnyThread
    Scoreboards scoreboards();

    /**
     * Mod machines acting as players (ADR-040). The default never asks plugins about a machine, so
     * a bridge without the platform half keeps compiling.
     */
    @AnyThread
    default MachineBridge machines() {
        return MachineBridge.none();
    }

    /** The recipes (ADR-069). Default: none, until the platform lists them. */
    @AnyThread
    default RecipeDirectory recipes() {
        return RecipeDirectory.none();
    }
}
