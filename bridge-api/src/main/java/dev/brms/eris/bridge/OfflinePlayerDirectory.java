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
}
