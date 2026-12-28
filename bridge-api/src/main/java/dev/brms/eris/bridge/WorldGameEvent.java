// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/** A game event is about to be posted in a world (ADR-070). */
public final class WorldGameEvent {

    private final WorldBridge world;
    private final String eventKey;
    private final LocationRecord at;
    private final Optional<EntityBridge> source;
    private int radius;
    private boolean cancelled;

    public WorldGameEvent(
            WorldBridge world,
            String eventKey,
            LocationRecord at,
            Optional<EntityBridge> source,
            int radius) {
        this.world = Objects.requireNonNull(world, "world");
        this.eventKey = Objects.requireNonNull(eventKey, "eventKey");
        this.at = Objects.requireNonNull(at, "at");
        this.source = Objects.requireNonNull(source, "source");
        this.radius = radius;
    }

    public WorldBridge world() {
        return world;
    }

    public String eventKey() {
        return eventKey;
    }

    public LocationRecord at() {
        return at;
    }

    public Optional<EntityBridge> source() {
        return source;
    }

    public int radius() {
        return radius;
    }

    /**
     * Changes the radius, kept between 0 and 64. Setting the current value changes nothing, so a
     * mod's larger radius that a plugin did not change stays.
     */
    public void radius(int radius) {
        if (radius != this.radius) {
            this.radius = Math.max(0, Math.min(64, radius));
        }
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
