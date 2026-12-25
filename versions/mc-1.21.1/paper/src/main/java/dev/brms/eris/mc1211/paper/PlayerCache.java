// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ProfileData;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the server has told this binding about players, readable from any thread. The offline player
 * directory of the bridge is a main-thread contract, but plugins (Vault economies, PlaceholderAPI,
 * async chat) ask for names and flags from worker threads; those calls are answered from here, and
 * every main-thread read of the directory refreshes it, field by field (a name read never touches
 * the player-data files that first/last played need). What a connected player's plugins rely on is
 * also filled when the player enters, so that no earlier main-thread read is needed (ADR-009
 * Amendment D).
 */
final class PlayerCache {

    /** One player's last known state. */
    static final class Known {
        volatile String name;
        volatile long first;
        volatile long last;
        volatile boolean played;
        volatile boolean banned;
        volatile boolean whitelisted;

        /** The profile of the player while last connected, properties included; else null. */
        volatile ProfileData profile;
    }

    private final ConcurrentHashMap<UUID, Known> known = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, UUID> byName = new ConcurrentHashMap<>();

    Known of(UUID uuid) {
        return known.computeIfAbsent(uuid, id -> new Known());
    }

    /** The cached state, without creating an entry. */
    Known peek(UUID uuid) {
        return known.get(uuid);
    }

    /** Records a name; a name that changes drops the old name index entry. */
    void name(UUID uuid, String name) {
        if (name == null || name.isEmpty()) {
            return;
        }
        Known entry = of(uuid);
        String previous = entry.name;
        entry.name = name;
        if (previous != null && !previous.equalsIgnoreCase(name)) {
            byName.remove(previous.toLowerCase(Locale.ROOT), uuid);
        }
        byName.put(name.toLowerCase(Locale.ROOT), uuid);
    }

    String name(UUID uuid) {
        Known entry = known.get(uuid);
        return entry == null ? null : entry.name;
    }

    Optional<UUID> uuidOf(String name) {
        return Optional.ofNullable(byName.get(name.toLowerCase(Locale.ROOT)));
    }

    /** Every player seen so far. */
    List<UUID> all() {
        return new ArrayList<>(known.keySet());
    }
}
