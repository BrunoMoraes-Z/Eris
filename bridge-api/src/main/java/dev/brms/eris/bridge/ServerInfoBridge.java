// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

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

    /**
     * The profile bans of the game's own list ({@code banned-players.json}) with the banned UUIDs,
     * without the expired ones (ADR-052).
     */
    @MainThread
    default List<ProfileBan> profileBans() {
        throw new UnsupportedOperationException("profileBans");
    }

    /**
     * Bans a profile in the game's own list and saves it, as {@code /ban} does. A ban of the same
     * UUID is replaced. A blank reason or source becomes the game's default text. An expiry in the
     * past is accepted and bans nobody. An online player is <b>not</b> kicked; that is the caller's
     * job. When the file cannot be written the game logs it and the ban holds until the restart.
     */
    @MainThread
    default void banProfile(ProfileBan ban) {
        throw new UnsupportedOperationException("banProfile");
    }

    /**
     * Removes the ban of a UUID from the game's own list and saves it.
     *
     * @return whether an unexpired ban was removed
     */
    @MainThread
    default boolean pardonProfile(UUID uuid) {
        throw new UnsupportedOperationException("pardonProfile");
    }

    /**
     * Bans the address {@code ban.target()} in the game's own list and saves it. The rules of
     * {@link #banProfile} apply.
     */
    @MainThread
    default void banIp(BanEntry ban) {
        throw new UnsupportedOperationException("banIp");
    }

    /**
     * Removes the ban of an address from the game's own list and saves it.
     *
     * @return whether an unexpired ban was removed
     */
    @MainThread
    default boolean pardonIp(String address) {
        throw new UnsupportedOperationException("pardonIp");
    }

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
