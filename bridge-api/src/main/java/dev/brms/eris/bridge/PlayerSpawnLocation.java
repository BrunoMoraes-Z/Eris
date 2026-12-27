// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A real player who logs in is about to be placed in the world, and the place may still be changed
 * (ADR-067; {@code PlayerSpawnLocationEvent} of the Spigot API). It fires at every login, after the
 * saved data was read and before the client is told which world it joins, so another world costs no
 * dimension change and fires no {@link PlayerChangedWorld}. Not cancellable.
 *
 * <p>The player is not in the player list or in a world yet and has no connection: a handler reads
 * the player and must not teleport or message the player. A respawn fires {@link PlayerRespawn}
 * instead.
 *
 * <p>Main-thread confined: a handler must not retain the instance.
 */
public final class PlayerSpawnLocation {

    private final PlayerBridge player;
    private LocationRecord location;

    /**
     * @param location the saved position, or the world spawn the game chose for a new player
     */
    public PlayerSpawnLocation(PlayerBridge player, LocationRecord location) {
        this.player = Objects.requireNonNull(player, "player");
        this.location = Objects.requireNonNull(location, "location");
    }

    public PlayerBridge player() {
        return player;
    }

    public LocationRecord location() {
        return location;
    }

    /**
     * Places the player there instead. The game's own place stays when the world is not loaded. The
     * place is not checked for safety, as on Paper.
     */
    public void location(LocationRecord location) {
        this.location = Objects.requireNonNull(location, "location");
    }
}
