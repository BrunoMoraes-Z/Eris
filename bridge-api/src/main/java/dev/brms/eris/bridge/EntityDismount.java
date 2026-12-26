// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * An entity is about to leave what it rides (ADR-062). Bukkit: {@code VehicleExitEvent} when the
 * mount is a {@code Vehicle} and the rider a living entity, then, unless that was cancelled, {@code
 * EntityDismountEvent}.
 *
 * <p>During the event {@link EntityBridge#vehicle()} of the rider is empty, as on Paper, and the
 * rider cannot mount anything. A cancel keeps it riding. Never fired for a rider that is not in a
 * world or for a {@code FakePlayer}.
 *
 * <p>Main-thread confined: a handler must not retain the instance.
 */
public final class EntityDismount {

    private final EntityBridge rider;
    private final EntityBridge mount;
    private final boolean cancellable;
    private boolean cancelled;

    public EntityDismount(EntityBridge rider, EntityBridge mount, boolean cancellable) {
        this.rider = Objects.requireNonNull(rider, "rider");
        this.mount = Objects.requireNonNull(mount, "mount");
        this.cancellable = cancellable;
    }

    public EntityBridge rider() {
        return rider;
    }

    /** What it leaves. */
    public EntityBridge mount() {
        return mount;
    }

    /**
     * Whether a cancel counts. False when the ride cannot go on: one side is removed or dead, the
     * player is disconnecting, one side changes dimension, or the rider already mounts something
     * else. Keeping the ride then would leave a ghost rider or put one entity on two mounts.
     */
    public boolean cancellable() {
        return cancellable;
    }

    public boolean cancelled() {
        return cancelled;
    }

    /** Ignored while not {@link #cancellable()}, as Bukkit's events do. */
    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled && cancellable;
    }
}
