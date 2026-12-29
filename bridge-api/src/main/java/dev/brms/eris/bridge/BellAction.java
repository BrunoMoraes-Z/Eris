// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A bell rings, resonates or reveals a raider. Main thread; a handler must not retain the instance.
 */
public final class BellAction {

    /** What the bell does; a {@link #cancelled()} resonance changes nothing. */
    public enum Kind {
        RING,
        RESONATE,
        REVEAL
    }

    private final BlockRef block;
    private final Kind kind;
    private final Optional<BlockSide> side;
    private final Optional<EntityBridge> entity;
    private List<EntityBridge> entities;
    private boolean cancelled;

    public BellAction(
            BlockRef block,
            Kind kind,
            Optional<BlockSide> side,
            Optional<EntityBridge> entity,
            List<EntityBridge> entities) {
        this.block = Objects.requireNonNull(block, "block");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.side = Objects.requireNonNull(side, "side");
        this.entity = Objects.requireNonNull(entity, "entity");
        this.entities = List.copyOf(entities);
    }

    public BlockRef block() {
        return block;
    }

    public Kind kind() {
        return kind;
    }

    public Optional<BlockSide> side() {
        return side;
    }

    /** Who rings, or the raider revealed. */
    public Optional<EntityBridge> entity() {
        return entity;
    }

    /** The entities the bell resonates on. */
    public List<EntityBridge> entities() {
        return entities;
    }

    public void entities(List<EntityBridge> entities) {
        this.entities = List.copyOf(entities);
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
