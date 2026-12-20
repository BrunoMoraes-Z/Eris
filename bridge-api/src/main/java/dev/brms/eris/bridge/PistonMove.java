// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;

/**
 * A piston is about to extend or retract, fired on the main thread before anything moves (NeoForge
 * {@code PistonEvent.Pre}). {@code moved} are the blocks the piston will push or pull, resolved the
 * way the piston does. Cancelling stops the move and leaves every block, mod blocks included, where
 * it is. A piston with an unresolvable structure (it cannot move) reports an empty list.
 */
public final class PistonMove {

    private final String worldKey;
    private final BlockCoord position;
    private final BlockSide direction;
    private final boolean extending;
    private final List<BlockCoord> moved;
    private boolean cancelled;

    public PistonMove(
            String worldKey,
            BlockCoord position,
            BlockSide direction,
            boolean extending,
            List<BlockCoord> moved) {
        this.worldKey = worldKey;
        this.position = position;
        this.direction = direction;
        this.extending = extending;
        this.moved = moved;
    }

    public String worldKey() {
        return worldKey;
    }

    /** The piston block. */
    public BlockCoord position() {
        return position;
    }

    /** The side the piston faces. */
    public BlockSide direction() {
        return direction;
    }

    public boolean extending() {
        return extending;
    }

    public List<BlockCoord> moved() {
        return moved;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
