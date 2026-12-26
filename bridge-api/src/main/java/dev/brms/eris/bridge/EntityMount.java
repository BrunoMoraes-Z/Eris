// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * An entity is about to ride another one (ADR-062). Bukkit: {@code VehicleEnterEvent} when the
 * mount is a {@code Vehicle} and the rider a living entity, then, unless that was cancelled, {@code
 * EntityMountEvent}. One payload for both, because it is one decision of the game.
 *
 * <p>Fired only when the game would go on: its own conditions hold (or the ride is forced) and no
 * mod refused. Fired for plugin calls too, as on Paper. Never fired for a rider that is not in a
 * world yet (loading, spawning with a rider) or for a {@code FakePlayer}. A cancel leaves the rider
 * where it is, also on what it rides now.
 *
 * <p>Main-thread confined: a handler must not retain the instance.
 */
public final class EntityMount {

    private final EntityBridge rider;
    private final EntityBridge mount;
    private boolean cancelled;

    public EntityMount(EntityBridge rider, EntityBridge mount) {
        this.rider = Objects.requireNonNull(rider, "rider");
        this.mount = Objects.requireNonNull(mount, "mount");
    }

    public EntityBridge rider() {
        return rider;
    }

    /** What it is about to ride: a vehicle, an animal, a mod's seat or contraption. */
    public EntityBridge mount() {
        return mount;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
