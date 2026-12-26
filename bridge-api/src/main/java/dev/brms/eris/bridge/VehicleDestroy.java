// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A vehicle is about to break because of damage or a fall (ADR-062). Bukkit: {@code
 * VehicleDestroyEvent}. Fired before anything drops. A cancel keeps the vehicle: after a hit its
 * damage is set to 40, just below the point where it breaks, as on Paper; after a fall nothing else
 * happens.
 *
 * <p>Not fired for a vehicle that the game or a mod removes in another way, for example with {@code
 * /kill}, in the void, or when a mod turns it back into an item.
 *
 * <p>Main-thread confined: a handler must not retain the instance.
 */
public final class VehicleDestroy {

    private final EntityBridge vehicle;
    private final Optional<EntityBridge> attacker;
    private boolean cancelled;

    public VehicleDestroy(EntityBridge vehicle, Optional<EntityBridge> attacker) {
        this.vehicle = Objects.requireNonNull(vehicle, "vehicle");
        this.attacker = Objects.requireNonNull(attacker, "attacker");
    }

    public EntityBridge vehicle() {
        return vehicle;
    }

    /** As {@link VehicleDamage#attacker()}; empty for a fall. */
    public Optional<EntityBridge> attacker() {
        return attacker;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
