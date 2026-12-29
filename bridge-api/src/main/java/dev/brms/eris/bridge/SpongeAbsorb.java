// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A sponge is about to take water. A block a plugin removes keeps its water. Main thread; a handler
 * must not retain the instance.
 */
public final class SpongeAbsorb {

    private final BlockRef block;
    private final BlockChanges changes;
    private boolean cancelled;

    public SpongeAbsorb(BlockRef block, BlockChanges changes) {
        this.block = Objects.requireNonNull(block, "block");
        this.changes = Objects.requireNonNull(changes, "changes");
    }

    public BlockRef block() {
        return block;
    }

    public BlockChanges changes() {
        return changes;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
