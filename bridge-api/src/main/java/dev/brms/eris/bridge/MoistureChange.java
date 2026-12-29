// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * The moisture of farmland is about to change. Main thread; a handler must not retain the instance.
 */
public final class MoistureChange {

    private final BlockRef block;
    private String newState;
    private boolean cancelled;

    public MoistureChange(BlockRef block, String newState) {
        this.block = Objects.requireNonNull(block, "block");
        this.newState = Objects.requireNonNull(newState, "newState");
    }

    public BlockRef block() {
        return block;
    }

    public String newState() {
        return newState;
    }

    public void newState(String newState) {
        this.newState = Objects.requireNonNull(newState, "newState");
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
