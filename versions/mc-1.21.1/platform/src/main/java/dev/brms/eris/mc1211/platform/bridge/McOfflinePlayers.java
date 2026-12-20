// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.OfflinePlayerBridge;
import dev.brms.eris.bridge.OfflinePlayerDirectory;
import dev.brms.eris.bridge.PlayerBridge;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;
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

    private final MinecraftServer server;
    private final McPermissions permissions;
    private final Supplier<ErisGameBridge> bridge;

    McOfflinePlayers(
            MinecraftServer server, McPermissions permissions, Supplier<ErisGameBridge> bridge) {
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
            };
    private final Consumer<PlayerEvent.PlayerLoggedOutEvent> quitListener =
            event -> firstSession.remove(event.getEntity().getUUID());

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
        var cache = server.getProfileCache();
        return cache == null ? Optional.empty() : cache.get(uuid);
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
            if (matches(entry.getUser(), wanted)) {
                return Optional.of(entry.getUser().getId());
            }
        }
        for (UserWhiteListEntry entry : server.getPlayerList().getWhiteList().getEntries()) {
            if (matches(entry.getUser(), wanted)) {
                return Optional.of(entry.getUser().getId());
            }
        }
        for (UserBanListEntry entry : server.getPlayerList().getBans().getEntries()) {
            if (matches(entry.getUser(), wanted)) {
                return Optional.of(entry.getUser().getId());
            }
        }
        for (UUID uuid : playerDataUuids()) {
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
        Path dir = playerData();
        List<UUID> result = new ArrayList<>();
        if (!Files.isDirectory(dir)) {
            return result;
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
        }
        return result;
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
            return server.getPlayerList().getBans().isBanned(profile(uuid));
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
