// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A block is about to hear a game event (ADR-069). Cancelled: the listener does not hear it. Main
 * thread; a handler must not retain the instance.
 */
public final class BlockGameEvent {

    private final String eventKey;
    private final BlockRef block;
    private final Optional<EntityBridge> source;
    private boolean cancelled;

    public BlockGameEvent(String eventKey, BlockRef block, Optional<EntityBridge> source) {
        this.eventKey = Objects.requireNonNull(eventKey, "eventKey");
        this.block = Objects.requireNonNull(block, "block");
        this.source = Objects.requireNonNull(source, "source");
    }

    public String eventKey() {
        return eventKey;
    }

    /** Where the listener is; a warden's position too. */
    public BlockRef block() {
        return block;
    }

    public Optional<EntityBridge> source() {
        return source;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
