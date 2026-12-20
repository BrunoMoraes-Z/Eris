// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;

/**
 * A piston is about to extend or retract, fired on the main thread before anything moves (NeoForge
 * {@code PistonEvent.Pre}). {@code moved} are the blocks the piston will push or pull, resolved the
 * way the piston does. Cancelling stops the move and leaves every block, mod blocks included, where
 * it is. A piston with an unresolvable structure (it cannot move) reports an empty list.
 */
public final class PistonMove implements Vetoable {

    private final String worldKey;
    private final BlockCoord position;
    private final BlockSide direction;
    private final boolean extending;
    private final List<BlockCoord> moved;
    private final boolean vetoed;
    private boolean cancelled;

    /**
     * Creates the payload for an event a mod cancelled when {@code vetoed} is true (ADR-028). A
     * vetoed payload starts cancelled; the platform discards whatever the plugins do to it.
     */
    public PistonMove(
            String worldKey,
            BlockCoord position,
            BlockSide direction,
            boolean extending,
            List<BlockCoord> moved,
            boolean vetoed) {
        this.worldKey = worldKey;
        this.position = position;
        this.direction = direction;
        this.extending = extending;
        this.moved = moved;
        this.vetoed = vetoed;
        this.cancelled = vetoed;
    }

    /** Creates the payload for an event no mod cancelled ({@code vetoed = false}). */
    public PistonMove(
            String worldKey,
            BlockCoord position,
            BlockSide direction,
            boolean extending,
            List<BlockCoord> moved) {
        this(worldKey, position, direction, extending, moved, false);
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

    /**
     * Whether a mod cancelled the NeoForge event before the bridge ran (ADR-028). When true the
     * game action stays cancelled whatever a plugin writes to this payload: the platform applies
     * nothing. Set at construction, so it is safe to read from the main thread only like the rest
     * of the payload.
     */
    @Override
    public boolean vetoed() {
        return vetoed;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
