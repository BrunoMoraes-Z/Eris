// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.google.common.base.Suppliers;
import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.OfflinePlayerBridge;
import dev.brms.eris.bridge.OfflinePlayerDirectory;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.meta.config.ErisConfigDefaults;
import dev.brms.eris.meta.config.ErisConfigFile;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.server.players.UserBanListEntry;
import net.minecraft.server.players.UserWhiteListEntry;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * Players that may be offline, read through the vanilla server lists with no Mixin: online players,
 * {@code ops.json}, {@code whitelist.json}, {@code banned-players.json}, the profile cache and the
 * {@code playerdata} directory. Everything is main-thread. Lookups by name are cache-only: {@code
 * GameProfileCache.get(String)} would block on a Mojang request for a name it has never seen, so a
 * name that none of those sources knows is simply absent.
 */
final class McOfflinePlayers implements OfflinePlayerDirectory {

    /** An older data file proves nothing about who holds a name now (ADR-054). */
    private static final Duration OWNER_PROOF = Duration.ofDays(30);

    private final MinecraftServer server;
    private final McPermissions permissions;
    private final Supplier<ErisGameBridge> bridge;
    private final Function<UUID, Optional<GameProfile>> profileCache;
    private final BooleanSupplier mojangProxy;

    /** How long name searches reuse one scan of the data directory (tens of ms at 10k files). */
    private static final Duration LISTING_AGE = Duration.ofSeconds(5);

    private final long listingNanos;
    private Set<UUID> listing;
    private long listedAt;

    McOfflinePlayers(
            MinecraftServer server, McPermissions permissions, Supplier<ErisGameBridge> bridge) {
        this(
                server,
                permissions,
                bridge,
                uuid -> cacheEntry(server, uuid),
                // Read once, when first needed: proxy flags take effect at a restart.
                Suppliers.memoize(() ->
                        mojangProxy(server.getServerDirectory().resolve(ErisConfigFile.FILE_NAME)))
                        ::get,
                LISTING_AGE);
    }

    /** The GameTest server has no profile cache, so the tests bring their own. */
    McOfflinePlayers(
            MinecraftServer server,
            McPermissions permissions,
            Supplier<ErisGameBridge> bridge,
            Function<UUID, Optional<GameProfile>> profileCache,
            BooleanSupplier mojangProxy,
            Duration listingAge) {
        this.profileCache = profileCache;
        this.mojangProxy = mojangProxy;
        this.listingNanos = listingAge.toNanos();
        this.server = server;
        this.permissions = permissions;
        this.bridge = bridge;
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, joinListener);
        NeoForge.EVENT_BUS.addListener(quitListener);
    }

    /**
     * The players whose data file did not exist when they joined, for as long as they stay. Paper's
     * {@code CraftPlayer#hasPlayedBefore} is decided once at join, so a brand-new player answers
     * {@code false} for the whole first session (GriefPrevention's fresh-spawn PvP protection
     * depends on it) even though the game writes the data file while they are online.
     */
    private final java.util.Set<UUID> firstSession = ConcurrentHashMap.newKeySet();

    private final Consumer<PlayerEvent.PlayerLoggedInEvent> joinListener =
            event -> {
                UUID id = event.getEntity().getUUID();
                if (!Files.isRegularFile(playerData().resolve(id + ".dat"))) {
                    firstSession.add(id);
                }
                addToListing(id);
            };
    private final Consumer<PlayerEvent.PlayerLoggedOutEvent> quitListener =
            event -> {
                firstSession.remove(event.getEntity().getUUID());
                addToListing(event.getEntity().getUUID());
            };

    /** Removes the listeners. */
    void close() {
        NeoForge.EVENT_BUS.unregister(joinListener);
        NeoForge.EVENT_BUS.unregister(quitListener);
    }

    @Override
    public OfflinePlayerBridge byUuid(UUID uuid) {
        return new Offline(uuid);
    }

    @Override
    public Optional<OfflinePlayerBridge> byName(String name) {
        return nameToUuid(name).map(Offline::new);
    }

    @Override
    public List<OfflinePlayerBridge> known() {
        Map<UUID, OfflinePlayerBridge> all = new LinkedHashMap<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            all.computeIfAbsent(player.getUUID(), Offline::new);
        }
        for (UUID uuid : playerDataUuids()) {
            all.computeIfAbsent(uuid, Offline::new);
        }
        addAll(all, operators());
        addAll(all, whitelisted());
        addAll(all, banned());
        return List.copyOf(all.values());
    }

    private static void addAll(Map<UUID, OfflinePlayerBridge> all, List<OfflinePlayerBridge> list) {
        for (OfflinePlayerBridge player : list) {
            all.putIfAbsent(player.uuid(), player);
        }
    }

    @Override
    public List<OfflinePlayerBridge> operators() {
        List<OfflinePlayerBridge> result = new ArrayList<>();
        for (ServerOpListEntry entry : server.getPlayerList().getOps().getEntries()) {
            if (entry.getUser() != null) {
                result.add(new Offline(entry.getUser().getId()));
            }
        }
        return result;
    }

    @Override
    public List<OfflinePlayerBridge> whitelisted() {
        List<OfflinePlayerBridge> result = new ArrayList<>();
        for (UserWhiteListEntry entry : server.getPlayerList().getWhiteList().getEntries()) {
            if (entry.getUser() != null) {
                result.add(new Offline(entry.getUser().getId()));
            }
        }
        return result;
    }

    @Override
    public List<OfflinePlayerBridge> banned() {
        List<OfflinePlayerBridge> result = new ArrayList<>();
        for (UserBanListEntry entry : server.getPlayerList().getBans().getEntries()) {
            if (entry.getUser() != null && !expired(entry)) {
                result.add(new Offline(entry.getUser().getId()));
            }
        }
        return result;
    }

    /** The name of a player, from the cache-only sources; empty when none knows the UUID. */
    Optional<String> nameOf(UUID uuid) {
        ServerPlayer online = server.getPlayerList().getPlayer(uuid);
        if (online != null) {
            return Optional.of(online.getGameProfile().getName());
        }
        Optional<GameProfile> cached = cachedProfile(uuid);
        if (cached.isPresent()) {
            return Optional.of(cached.get().getName());
        }
        GameProfile listed = listedProfile(uuid);
        return listed == null || listed.getName() == null || listed.getName().isBlank()
                ? Optional.empty()
                : Optional.of(listed.getName());
    }

    /** The profile cache entry of a UUID; cache-only, empty when the server has no cache. */
    Optional<GameProfile> cachedProfile(UUID uuid) {
        return profileCache.apply(uuid);
    }

    private static Optional<GameProfile> cacheEntry(MinecraftServer server, UUID uuid) {
        var cache = server.getProfileCache();
        return cache == null ? Optional.empty() : cache.get(uuid);
    }

    /**
     * The player who holds {@code name} now, with the server's proof for it (ADR-054 section 2):
     * the online player; else the only UUID recorded under the name, if its cached profile still
     * has it and it played recently; else, without Mojang identities, the offline UUID of the name.
     * Empty when in doubt, because the caller bans by the answer.
     */
    Optional<GameProfile> currentOwner(String name) {
        List<GameProfile> online = new ArrayList<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.getGameProfile().getName().equalsIgnoreCase(name)) {
                online.add(player.getGameProfile());
            }
        }
        if (!online.isEmpty()) {
            return only(online, name);
        }
        Optional<Set<UUID>> dataFiles = recentPlayerData();
        if (dataFiles.isEmpty()) {
            return Optional.empty(); // a second holder could be among the files
        }
        Map<UUID, Set<String>> recorded = new LinkedHashMap<>();
        for (ServerOpListEntry entry : server.getPlayerList().getOps().getEntries()) {
            recordListed(recorded, entry.getUser(), name);
        }
        for (UserWhiteListEntry entry : server.getPlayerList().getWhiteList().getEntries()) {
            recordListed(recorded, entry.getUser(), name);
        }
        for (UserBanListEntry entry : server.getPlayerList().getBans().getEntries()) {
            recordListed(recorded, entry.getUser(), name);
        }
        for (UUID uuid : dataFiles.get()) {
            cachedProfile(uuid).ifPresent(profile -> record(recorded, profile, name));
        }
        if (recorded.size() == 1) {
            UUID uuid = recorded.keySet().iterator().next();
            Optional<GameProfile> cached =
                    cachedProfile(uuid).filter(profile -> name.equalsIgnoreCase(profile.getName()));
            if (cached.isPresent() && playedRecently(uuid)) {
                return cached;
            }
        }
        if (server.usesAuthentication()) {
            return Optional.empty();
        }
        List<GameProfile> offline = new ArrayList<>();
        recorded.forEach((uuid, spellings) -> {
            for (String spelling : spellings) {
                if (UUIDUtil.createOfflinePlayerUUID(spelling).equals(uuid)) {
                    offline.add(new GameProfile(uuid, spelling));
                }
            }
        });
        // Behind a proxy with Mojang identities an offline UUID is a leftover, not the player.
        // Any other UUID under the name, such as one a login plugin gave, makes the offline one
        // doubtful. The proxy flags are read only when the answer depends on them.
        if (offline.isEmpty() || !allOffline(recorded) || mojangProxy.getAsBoolean()) {
            return Optional.empty();
        }
        return only(offline, name);
    }

    /**
     * Whether {@code eris.toml} declares a proxy that forwards Mojang identities (Paper's {@code
     * isProxyOnlineMode}). An unreadable file counts as yes: the caller must not guess an owner.
     */
    static boolean mojangProxy(Path file) {
        ErisConfigFile config;
        try {
            config = ErisConfigFile.read(file);
        } catch (IOException | RuntimeException unreadable) {
            return true;
        }
        return config.getBoolean(
                        ErisConfigDefaults.PROXY, "bungeecord", ErisConfigDefaults.PROXY_BUNGEECORD)
                || config.getBoolean(
                                ErisConfigDefaults.PROXY_VELOCITY,
                                "enabled",
                                ErisConfigDefaults.PROXY_VELOCITY_ENABLED)
                        && config.getBoolean(
                                ErisConfigDefaults.PROXY_VELOCITY,
                                "online-mode",
                                ErisConfigDefaults.PROXY_VELOCITY_ONLINE_MODE);
    }

    private static boolean allOffline(Map<UUID, Set<String>> recorded) {
        return recorded.entrySet().stream()
                .allMatch(player ->
                        player.getValue().stream()
                                .anyMatch(spelling ->
                                        UUIDUtil.createOfflinePlayerUUID(spelling)
                                                .equals(player.getKey())));
    }

    /**
     * An entry of the op, whitelist or ban list keeps the name it was made with: one whose player
     * the profile cache knows by another name is stale.
     */
    private boolean stale(GameProfile listed, String name) {
        return cachedProfile(listed.getId())
                .filter(cached -> !name.equalsIgnoreCase(cached.getName()))
                .isPresent();
    }

    private void recordListed(Map<UUID, Set<String>> recorded, GameProfile listed, String name) {
        if (listed != null && !stale(listed, name)) {
            record(recorded, listed, name);
        }
    }

    private static void record(Map<UUID, Set<String>> recorded, GameProfile profile, String name) {
        if (profile != null && name.equalsIgnoreCase(profile.getName())) {
            recorded.computeIfAbsent(profile.getId(), id -> new LinkedHashSet<>())
                    .add(profile.getName());
        }
    }

    /** The single candidate, or among several the only one with the exact spelling. */
    private static Optional<GameProfile> only(List<GameProfile> candidates, String name) {
        if (candidates.size() == 1) {
            return Optional.of(candidates.get(0));
        }
        List<GameProfile> exact =
                candidates.stream().filter(profile -> name.equals(profile.getName())).toList();
        return exact.size() == 1 ? Optional.of(exact.get(0)) : Optional.empty();
    }

    private boolean playedRecently(UUID uuid) {
        try {
            return Files.getLastModifiedTime(playerData().resolve(uuid + ".dat"))
                    .toInstant()
                    .isAfter(Instant.now().minus(OWNER_PROOF));
        } catch (IOException e) {
            return false;
        }
    }

    private GameProfile listedProfile(UUID uuid) {
        for (ServerOpListEntry entry : server.getPlayerList().getOps().getEntries()) {
            if (entry.getUser() != null && entry.getUser().getId().equals(uuid)) {
                return entry.getUser();
            }
        }
        for (UserWhiteListEntry entry : server.getPlayerList().getWhiteList().getEntries()) {
            if (entry.getUser() != null && entry.getUser().getId().equals(uuid)) {
                return entry.getUser();
            }
        }
        for (UserBanListEntry entry : server.getPlayerList().getBans().getEntries()) {
            if (entry.getUser() != null && entry.getUser().getId().equals(uuid)) {
                return entry.getUser();
            }
        }
        return null;
    }

    private Optional<UUID> nameToUuid(String name) {
        ServerPlayer online = server.getPlayerList().getPlayerByName(name);
        if (online != null) {
            return Optional.of(online.getUUID());
        }
        String wanted = name.toLowerCase(Locale.ROOT);
        for (ServerOpListEntry entry : server.getPlayerList().getOps().getEntries()) {
            if (matches(entry.getUser(), wanted) && !stale(entry.getUser(), wanted)) {
                return Optional.of(entry.getUser().getId());
            }
        }
        for (UserWhiteListEntry entry : server.getPlayerList().getWhiteList().getEntries()) {
            if (matches(entry.getUser(), wanted) && !stale(entry.getUser(), wanted)) {
                return Optional.of(entry.getUser().getId());
            }
        }
        for (UserBanListEntry entry : server.getPlayerList().getBans().getEntries()) {
            if (matches(entry.getUser(), wanted) && !stale(entry.getUser(), wanted)) {
                return Optional.of(entry.getUser().getId());
            }
        }
        for (UUID uuid : recentPlayerData().orElse(Set.of())) {
            Optional<GameProfile> cached = cachedProfile(uuid);
            if (cached.isPresent() && wanted.equalsIgnoreCase(cached.get().getName())) {
                return Optional.of(uuid);
            }
        }
        return Optional.empty();
    }

    private static boolean expired(UserBanListEntry entry) {
        Date expires = entry.getExpires();
        return expires != null && expires.before(new Date());
    }

    private static boolean matches(GameProfile profile, String lowerName) {
        return profile != null
                && profile.getName() != null
                && profile.getName().toLowerCase(Locale.ROOT).equals(lowerName);
    }

    private Path playerData() {
        return server.getWorldPath(LevelResource.PLAYER_DATA_DIR);
    }

    private List<UUID> playerDataUuids() {
        return listPlayerData().orElse(List.of());
    }

    /**
     * For name searches: one listing serves them for a few seconds, and whoever joins or quits
     * meanwhile is added to it.
     */
    private Optional<Set<UUID>> recentPlayerData() {
        if (listing == null || System.nanoTime() - listedAt >= listingNanos) {
            listing = listPlayerData().<Set<UUID>>map(LinkedHashSet::new).orElse(null);
            listedAt = System.nanoTime();
        }
        return Optional.ofNullable(listing);
    }

    private void addToListing(UUID uuid) {
        if (listing != null) {
            listing.add(uuid);
        }
    }

    /** The UUIDs with a data file; empty when the directory could not be read. */
    private Optional<List<UUID>> listPlayerData() {
        Path dir = playerData();
        List<UUID> result = new ArrayList<>();
        if (!Files.isDirectory(dir)) {
            return Optional.of(result);
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.dat")) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                try {
                    result.add(UUID.fromString(name.substring(0, name.length() - 4)));
                } catch (IllegalArgumentException notAPlayerFile) {
                    // Skip files that are not <uuid>.dat.
                }
            }
        } catch (IOException e) {
            permissions
                    .logger()
                    .log(System.Logger.Level.WARNING, "Could not list " + dir + ": " + e);
            return Optional.empty();
        }
        return Optional.of(result);
    }

    private GameProfile profile(UUID uuid) {
        return new GameProfile(uuid, nameOf(uuid).orElse(""));
    }

    /** A player by UUID; every call reads the live lists. */
    private final class Offline implements OfflinePlayerBridge {

        private final UUID uuid;

        Offline(UUID uuid) {
            this.uuid = uuid;
        }

        @Override
        public UUID uuid() {
            return uuid;
        }

        @Override
        public Optional<String> name() {
            return nameOf(uuid);
        }

        @Override
        public long firstPlayed() {
            Path file = playerData().resolve(uuid + ".dat");
            try {
                return Files.readAttributes(file, BasicFileAttributes.class)
                        .creationTime()
                        .toMillis();
            } catch (IOException e) {
                return 0L;
            }
        }

        @Override
        public long lastPlayed() {
            if (isOnline()) {
                return System.currentTimeMillis();
            }
            try {
                return Files.getLastModifiedTime(playerData().resolve(uuid + ".dat")).toMillis();
            } catch (IOException e) {
                return 0L;
            }
        }

        @Override
        public boolean hasPlayedBefore() {
            if (isOnline()) {
                return !firstSession.contains(uuid);
            }
            return Files.isRegularFile(playerData().resolve(uuid + ".dat"));
        }

        @Override
        public boolean isOnline() {
            return server.getPlayerList().getPlayer(uuid) != null;
        }

        @Override
        public boolean isOp() {
            return permissions.isOp(uuid);
        }

        @Override
        public void setOp(boolean op) {
            permissions.setOp(uuid, op);
        }

        @Override
        public boolean isBanned() {
            // Not isBanned: that one still counts an expired entry. get drops those first.
            return server.getPlayerList().getBans().get(profile(uuid)) != null;
        }

        @Override
        public boolean isWhitelisted() {
            return server.getPlayerList().getWhiteList().isWhiteListed(profile(uuid));
        }

        @Override
        public void setWhitelisted(boolean whitelisted) {
            GameProfile profile = profile(uuid);
            if (whitelisted) {
                server.getPlayerList().getWhiteList().add(new UserWhiteListEntry(profile));
            } else {
                server.getPlayerList().getWhiteList().remove(profile);
            }
        }

        @Override
        public Optional<PlayerBridge> player() {
            return bridge.get().player(uuid);
        }
    }
}
