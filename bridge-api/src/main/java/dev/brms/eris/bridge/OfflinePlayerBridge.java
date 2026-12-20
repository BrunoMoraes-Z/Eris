// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;
import java.util.UUID;

/**
 * A player known to the server, online or not. Identity is the UUID. Reads are snapshots of the
 * server's own data (player data, op, ban and whitelist lists).
 */
@MainThread
public interface OfflinePlayerBridge {

    /** The player's UUID. */
    @AnyThread
    UUID uuid();

    /** The last known name, empty when the server never saw one. */
    Optional<String> name();

    /** Epoch millis of the first join, {@code 0} when the player never played. */
    long firstPlayed();

    /** Epoch millis of the last join or quit, {@code 0} when the player never played. */
    long lastPlayed();

    /**
     * Whether the player has played on this server before. Paper's rule ({@code
     * CraftPlayer#hasPlayedBefore}, build 133): for a connected player it is decided once at join,
     * so a player with no data file at that moment answers {@code false} for the whole first
     * session, although the game writes the file while they are online. An offline player answers
     * from the data file. {@link #firstPlayed()} and {@link #lastPlayed()} read the file and the
     * clock and have no such session rule.
     */
    boolean hasPlayedBefore();

    /** Whether the player is connected now. */
    boolean isOnline();

    /** Whether the player is an operator. */
    boolean isOp();

    /** Grants or revokes operator status. */
    void setOp(boolean op);

    /** Whether the player is banned by profile. */
    boolean isBanned();

    /** Whether the player is on the whitelist. */
    boolean isWhitelisted();

    /** Adds or removes the player from the whitelist. */
    void setWhitelisted(boolean whitelisted);

    /** The connected player, when online. */
    Optional<PlayerBridge> player();
}
