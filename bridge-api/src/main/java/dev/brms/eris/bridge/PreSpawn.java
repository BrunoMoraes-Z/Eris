// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/** The game is about to create a mob. Main thread; a handler must not retain the instance. */
public final class PreSpawn {

    private final String typeKey;
    private final LocationRecord place;
    private final String reason;
    private final Optional<LocationRecord> spawner;
    private final Optional<EntityBridge> phantomTarget;
    private boolean abort;
    private boolean cancelled;

    public PreSpawn(
            String typeKey,
            LocationRecord place,
            String reason,
            Optional<LocationRecord> spawner,
            Optional<EntityBridge> phantomTarget,
            boolean abort) {
        this.typeKey = Objects.requireNonNull(typeKey, "typeKey");
        this.place = Objects.requireNonNull(place, "place");
        this.reason = Objects.requireNonNull(reason, "reason");
        this.spawner = Objects.requireNonNull(spawner, "spawner");
        this.phantomTarget = Objects.requireNonNull(phantomTarget, "phantomTarget");
        this.abort = abort;
    }

    public String typeKey() {
        return typeKey;
    }

    public LocationRecord place() {
        return place;
    }

    /** As {@link SpawnSource#reason()}. */
    public String reason() {
        return reason;
    }

    /** The block of a mob spawner. */
    public Optional<LocationRecord> spawner() {
        return spawner;
    }

    /** The player a phantom is for. */
    public Optional<EntityBridge> phantomTarget() {
        return phantomTarget;
    }

    /** Whether the game gives up the whole attempt. */
    public boolean abort() {
        return abort;
    }

    public void abort(boolean abort) {
        this.abort = abort;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
