// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A request to move an entity, built by the binding and executed by the platform.
 *
 * <p>The binding fires the Bukkit teleport event itself and passes the final destination here, so
 * executing a request never fires a teleport hook (see {@link EntityBridge#teleport}).
 *
 * @param to the destination, possibly in another world
 * @param reason the cause, carried for logging and for mods that care
 * @param retainVehicle keep riding the current vehicle (same-world only)
 * @param retainPassengers move the passengers along (same-world only)
 */
public record TeleportRequest(
        LocationRecord to, TeleportReason reason, boolean retainVehicle, boolean retainPassengers) {

    public TeleportRequest {
        if (to == null || reason == null) {
            throw new IllegalArgumentException("to and reason are required");
        }
    }

    /** A plain teleport: the entity dismounts, the passengers stay behind. */
    public static TeleportRequest of(LocationRecord to, TeleportReason reason) {
        return new TeleportRequest(to, reason, false, false);
    }
}
