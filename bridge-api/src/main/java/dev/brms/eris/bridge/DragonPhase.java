// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * The ender dragon is about to change its phase. Main thread; a handler must not retain the
 * instance.
 */
public final class DragonPhase {

    private final EntityBridge dragon;
    private final Optional<String> oldPhase;
    private String newPhase;
    private boolean cancelled;

    public DragonPhase(EntityBridge dragon, Optional<String> oldPhase, String newPhase) {
        this.dragon = Objects.requireNonNull(dragon, "dragon");
        this.oldPhase = Objects.requireNonNull(oldPhase, "oldPhase");
        this.newPhase = Objects.requireNonNull(newPhase, "newPhase");
    }

    public EntityBridge dragon() {
        return dragon;
    }

    public Optional<String> oldPhase() {
        return oldPhase;
    }

    /** Bukkit's name of the phase. */
    public String newPhase() {
        return newPhase;
    }

    public void newPhase(String newPhase) {
        this.newPhase = Objects.requireNonNull(newPhase, "newPhase");
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
