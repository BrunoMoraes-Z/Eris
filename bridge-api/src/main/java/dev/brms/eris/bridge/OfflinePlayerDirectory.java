// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Lookup of players that may be offline. Never contacts Mojang services. */
@MainThread
public interface OfflinePlayerDirectory {

    /** A player by UUID; always present, because Bukkit-style lookups never fail for a UUID. */
    OfflinePlayerBridge byUuid(UUID uuid);

    /** A player by exact name, case-insensitive, from the server's caches; empty when unknown. */
    Optional<OfflinePlayerBridge> byName(String name);

    /** Every player the server has data for. */
    List<OfflinePlayerBridge> known();

    /** Operators. */
    List<OfflinePlayerBridge> operators();

    /** Whitelisted players. */
    List<OfflinePlayerBridge> whitelisted();

    /** Profile-banned players. */
    List<OfflinePlayerBridge> banned();

    // --- ADR-072: silent defaults, so that a call without an implementation does no harm ---------

    /**
     * A statistic of any player (ADR-069): the live number of a player who is online, else the one
     * in the player's file, which is read on the calling thread. 0 when the player, the type or the
     * value is unknown.
     *
     * @param statTypeKey as {@link PlayerBridge#statistic}
     */
    @AnyThread
    default int statistic(UUID uuid, String statTypeKey, String valueKey) {
        return 0;
    }

    /**
     * What the file of a player says, read on the calling thread. Empty when there is no file. For
     * a player who is online it is as old as the last save: the binding asks the player instead.
     */
    @AnyThread
    default Optional<SavedPlayer> saved(UUID uuid) {
        return Optional.empty();
    }
}
