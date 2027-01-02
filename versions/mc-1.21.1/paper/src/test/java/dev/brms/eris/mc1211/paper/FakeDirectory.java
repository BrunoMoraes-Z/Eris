// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.OfflinePlayerBridge;
import dev.brms.eris.bridge.OfflinePlayerDirectory;
import dev.brms.eris.bridge.PlayerBridge;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** An in-memory player directory: players that never joined are unknown but always resolvable. */
final class FakeDirectory implements OfflinePlayerDirectory {
    /** What the players' files say (ADR-072). */
    final Map<UUID, dev.brms.eris.bridge.SavedPlayer> files = new ConcurrentHashMap<>();

    /** The numbers in the players' files, by {@code uuid|type|value}. */
    final Map<String, Integer> statistics = new ConcurrentHashMap<>();

    @Override
    public Optional<dev.brms.eris.bridge.SavedPlayer> saved(UUID uuid) {
        return Optional.ofNullable(files.get(uuid));
    }

    @Override
    public int statistic(UUID uuid, String statTypeKey, String valueKey) {
        return statistics.getOrDefault(uuid + "|" + statTypeKey + "|" + valueKey, 0);
    }


    /** One known player. */
    static final class Entry implements OfflinePlayerBridge {
        private final FakeBridge game;
        private final FakePermissions permissions;
        private final UUID uuid;
        String name;
        long first;
        long last;
        boolean played;
        boolean banned;
        boolean whitelisted;

        Entry(FakeBridge game, FakePermissions permissions, UUID uuid, String name) {
            this.game = game;
            this.permissions = permissions;
            this.uuid = uuid;
            this.name = name;
        }

        @Override
        public UUID uuid() {
            return uuid;
        }

        @Override
        public Optional<String> name() {
            return Optional.ofNullable(name);
        }

        @Override
        public long firstPlayed() {
            return first;
        }

        @Override
        public long lastPlayed() {
            return last;
        }

        @Override
        public boolean hasPlayedBefore() {
            return played;
        }

        @Override
        public boolean isOnline() {
            return game.player(uuid).isPresent();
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
            return banned || game.serverInfo.profileBanned(uuid);
        }

        @Override
        public boolean isWhitelisted() {
            return whitelisted;
        }

        @Override
        public void setWhitelisted(boolean whitelisted) {
            this.whitelisted = whitelisted;
        }

        @Override
        public Optional<PlayerBridge> player() {
            return game.player(uuid);
        }
    }

    private final FakeBridge game;
    private final FakePermissions permissions;
    private final Map<UUID, Entry> entries = new ConcurrentHashMap<>();

    FakeDirectory(FakeBridge game, FakePermissions permissions) {
        this.game = game;
        this.permissions = permissions;
    }

    /** Declares a player the server has data for. */
    Entry known(UUID uuid, String name) {
        Entry entry = entries.computeIfAbsent(uuid, id -> new Entry(game, permissions, id, name));
        entry.name = name;
        entry.played = true;
        return entry;
    }

    @Override
    public OfflinePlayerBridge byUuid(UUID uuid) {
        return entries.computeIfAbsent(uuid, id -> new Entry(game, permissions, id, null));
    }

    @Override
    public Optional<OfflinePlayerBridge> byName(String name) {
        return entries.values().stream()
                .filter(e -> e.name != null && e.name.equalsIgnoreCase(name))
                .map(e -> (OfflinePlayerBridge) e)
                .findFirst();
    }

    @Override
    public List<OfflinePlayerBridge> known() {
        return new ArrayList<>(entries.values().stream().filter(e -> e.played).toList());
    }

    @Override
    public List<OfflinePlayerBridge> operators() {
        return entries.values().stream()
                .filter(Entry::isOp)
                .map(e -> (OfflinePlayerBridge) e)
                .toList();
    }

    @Override
    public List<OfflinePlayerBridge> whitelisted() {
        return known().stream().filter(OfflinePlayerBridge::isWhitelisted).toList();
    }

    @Override
    public List<OfflinePlayerBridge> banned() {
        return known().stream().filter(OfflinePlayerBridge::isBanned).toList();
    }
}
