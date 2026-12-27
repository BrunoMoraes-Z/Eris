// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A player is about to respawn, fired on the main thread before the new player object is created.
 * The binding may move the respawn point. NeoForge: {@code PlayerRespawnPositionEvent}, fired by
 * {@code PlayerList.respawn} before the replacement {@code ServerPlayer} is built; it is mutable
 * (verified in 21.1.268), so no Mixin is needed. Not cancellable: vanilla cannot refuse a respawn.
 * {@code PlayerRespawnEvent} of NeoForge fires after the respawn and cannot change the location, so
 * it is not used for this hook. {@link RespawnCause#END_PORTAL} is the event's {@code
 * fromEndFight}, {@link RespawnCause#PLUGIN} a respawn that {@link PlayerBridge#respawn()} started
 * (ADR-067), {@link RespawnCause#DEATH} every other case. Confined to the main thread like {@link
 * PlayerChat}.
 */
public final class PlayerRespawn {

    private final PlayerBridge player;
    private final RespawnCause cause;
    private final boolean bedSpawn;
    private final boolean anchorSpawn;
    private LocationRecord location;

    public PlayerRespawn(
            PlayerBridge player,
            LocationRecord location,
            RespawnCause cause,
            boolean bedSpawn,
            boolean anchorSpawn) {
        this.player = player;
        this.location = java.util.Objects.requireNonNull(location, "location must not be null");
        this.cause = cause;
        this.bedSpawn = bedSpawn;
        this.anchorSpawn = anchorSpawn;
    }

    public PlayerBridge player() {
        return player;
    }

    public LocationRecord location() {
        return location;
    }

    public void location(LocationRecord location) {
        this.location = java.util.Objects.requireNonNull(location, "location must not be null");
    }

    public RespawnCause cause() {
        return cause;
    }

    public boolean bedSpawn() {
        return bedSpawn;
    }

    public boolean anchorSpawn() {
        return anchorSpawn;
    }
}
