// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A dead slime is about to split. Main thread; a handler must not retain the instance. */
public final class SlimeSplit {

    private final EntityBridge slime;
    private int count;
    private boolean cancelled;

    public SlimeSplit(EntityBridge slime, int count) {
        this.slime = Objects.requireNonNull(slime, "slime");
        this.count = count;
    }

    public EntityBridge slime() {
        return slime;
    }

    public int count() {
        return count;
    }

    /** Setting the current value changes nothing. Kept at 0 or more. */
    public void count(int count) {
        if (count != this.count) {
            this.count = Math.max(0, count);
        }
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
