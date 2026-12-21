// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.nio.file.Path;
import java.util.List;

/** Server-level facts and actions behind {@code Server} and {@code Bukkit} getters. */
public interface ServerInfoBridge {

    /** The player limit. */
    @AnyThread
    int maxPlayers();

    /** The message of the day, legacy formatted. */
    @AnyThread
    String motd();

    /** The bound address, empty when the server binds every interface. */
    @AnyThread
    String ip();

    /** The listening port. */
    @AnyThread
    int port();

    /** The directory that holds the world folders. */
    @AnyThread
    Path worldContainer();

    /** The plugins directory. */
    @AnyThread
    Path pluginsFolder();

    /** Tick statistics; cheap, read from the server's own tick time samples. */
    @AnyThread
    TickStats tickStats();

    /**
     * Sends legacy-formatted text to every online player and the console.
     *
     * @return the number of recipients
     */
    @MainThread
    int broadcast(String legacyText);

    /** Sends legacy-formatted text to online players holding {@code permission} and the console. */
    @MainThread
    int broadcast(String legacyText, String permission);

    /** Name bans. */
    @MainThread
    List<BanEntry> bannedNames();

    /** IP bans. */
    @MainThread
    List<BanEntry> bannedIps();

    /** Whether {@code address} is banned. */
    @MainThread
    boolean isIpBanned(String address);

    /** Whether the whitelist is enforced. */
    @MainThread
    boolean whitelistEnforced();

    /** Whether the server authenticates players against Mojang ({@code online-mode}). */
    @AnyThread
    boolean onlineMode();

    /** The game mode new players start in ({@code gamemode} in server.properties). */
    @AnyThread
    GameModeKind defaultGameMode();

    /** Whether players may hurt each other ({@code pvp} in server.properties). */
    @AnyThread
    boolean pvpAllowed();

    /**
     * The spawn protection radius of the dedicated server ({@code spawn-protection}), read live
     * from the game (ADR-022 Amendment C). There is no setter: Paper's {@code
     * Server#setSpawnRadius} only stores a value (Paper in {@code bukkit.yml}, Eris as {@code
     * [bukkit] spawn-radius} in {@code eris.toml}, ADR-032), never the game value, so the binding
     * does the same.
     */
    @AnyThread
    int spawnProtectionRadius();

    /** Whether the Nether is enabled ({@code allow-nether}), read live from the game. */
    @AnyThread
    boolean allowNether();

    /**
     * The idle kick timeout in minutes, 0 for none, read live from the game (ADR-022 Amendment D).
     */
    @AnyThread
    int playerIdleTimeout();

    /**
     * Sets the idle kick timeout in minutes, in memory only: like Paper's {@code
     * Server#setIdleTimeout} it never writes {@code server.properties} (ADR-022 Amendment D).
     */
    @MainThread
    void setPlayerIdleTimeout(int minutes);
}
