// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * What the file of a player who is offline says (ADR-072). A world that is not loaded now makes a
 * place empty.
 *
 * @param location where the player left
 * @param respawnPoint the bed, anchor or forced point
 * @param lastDeathPoint where the player died last
 * @param persistentData the data plugins stored on the player, in the form of {@link
 *     EntityBridge#persistentData}; an array of length 0 when there is none
 */
public record SavedPlayer(
        Optional<LocationRecord> location,
        Optional<LocationRecord> respawnPoint,
        Optional<LocationRecord> lastDeathPoint,
        byte[] persistentData) {
    public SavedPlayer {
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(respawnPoint, "respawnPoint");
        Objects.requireNonNull(lastDeathPoint, "lastDeathPoint");
        persistentData = persistentData.clone();
    }

    /** A copy; the caller owns it. */
    @Override
    public byte[] persistentData() {
        return persistentData.clone();
    }
}
