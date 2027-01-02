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

    /** IP bans. */
    @MainThread
    List<BanEntry> bannedIps();

    /**
     * The profile bans of the game's own list ({@code banned-players.json}) with the banned UUIDs,
     * without the expired ones (ADR-054).
     */
    @MainThread
    List<ProfileBan> profileBans();

    /**
     * Bans a profile in the game's own list and saves it, as {@code /ban} does. A ban of the same
     * UUID is replaced. A blank reason or source becomes the game's default text. An expiry in the
     * past is accepted and bans nobody. An online player is <b>not</b> kicked; that is the caller's
     * job. When the file cannot be written the game logs it and the ban holds until the restart.
     */
    @MainThread
    void banProfile(ProfileBan ban);

    /**
     * Removes the ban of a UUID from the game's own list and saves it.
     *
     * @return whether an unexpired ban was removed
     */
    @MainThread
    boolean pardonProfile(UUID uuid);

    /**
     * Bans the address {@code ban.target()} in the game's own list and saves it. The rules of
     * {@link #banProfile} apply.
     */
    @MainThread
    void banIp(BanEntry ban);

    /**
     * Removes the ban of an address from the game's own list and saves it.
     *
     * @return whether an unexpired ban was removed
     */
    @MainThread
    boolean pardonIp(String address);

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

    /** Server hooks (ADR-070). Default: hooks that never fire. */
    @AnyThread
    default ServerHooks hooks() {
        return ServerHooks.none();
    }

    /**
     * A client asked for the server list entry (ADR-069). <b>Not</b> the main thread, unlike {@link
     * #hooks()}: handlers run on a small platform pool and may block (ADR-009 Amendment G, see
     * {@link ServerPing}).
     */
    @AnyThread
    default HookPoint<ServerPing> ping() {
        return HookPoint.none();
    }

    // --- ADR-072: silent defaults, so that a call without an implementation does no harm ---------

    /** What the server was started with. Cheap enough to ask each time. */
    @AnyThread
    default ServerSettings settings() {
        return ServerSettings.DEFAULTS;
    }

    /** The nanoseconds of the last hundred ticks, a copy in the game's order (racy snapshot). */
    @AnyThread
    default long[] tickTimes() {
        return new long[0];
    }

    /** The data packs the server knows, in the game's order. */
    @MainThread
    default List<DataPackInfo> dataPacks() {
        return List.of();
    }

    /** Switches the whitelist, as {@code /whitelist on} does, and writes the setting. */
    @MainThread
    default void setWhitelistEnabled(boolean enabled) {}

    /** Whether players who are not on the whitelist are kicked when it changes. */
    @AnyThread
    default boolean kicksUnlisted() {
        return false;
    }

    @MainThread
    default void setKicksUnlisted(boolean kicks) {}

    /** Reads the whitelist file again. */
    @MainThread
    default void reloadWhitelist() {}

    /** Sets the mode of players who join for the first time; written to no file, as on Paper. */
    @MainThread
    default void setDefaultGameMode(GameModeKind mode) {}

    /** Sets the message of the day, legacy formatted; written to no file. */
    @MainThread
    default void setMotd(String motd) {}

    /** Sets the player limit; written to no file. */
    @MainThread
    default void setMaxPlayers(int players) {}

    /** Writes the files of every player who is online. */
    @MainThread
    default void savePlayers() {}

    /** Stops the server after this tick, as {@code /stop} does. Callable from any thread. */
    @AnyThread
    default void stop() {}
}
