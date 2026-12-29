// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A turtle is about to dig or lay eggs. Main thread; a handler must not retain the instance. */
public final class TurtleEggs {

    /** The step; only {@code LAY} reads the count. */
    public enum Kind {
        DIG,
        LAY
    }

    private final EntityBridge turtle;
    private final Kind kind;
    private final LocationRecord place;
    private int eggs;
    private boolean cancelled;

    public TurtleEggs(EntityBridge turtle, Kind kind, LocationRecord place, int eggs) {
        this.turtle = Objects.requireNonNull(turtle, "turtle");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.place = Objects.requireNonNull(place, "place");
        this.eggs = eggs;
    }

    public EntityBridge turtle() {
        return turtle;
    }

    public Kind kind() {
        return kind;
    }

    public LocationRecord place() {
        return place;
    }

    public int eggs() {
        return eggs;
    }

    /** Setting the current value changes nothing. Kept within 1 and 4. */
    public void eggs(int eggs) {
        if (eggs != this.eggs) {
            this.eggs = Math.min(4, Math.max(1, eggs));
        }
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
