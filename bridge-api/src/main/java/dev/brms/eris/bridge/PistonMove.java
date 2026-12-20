// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;

/**
 * A piston is about to extend or retract, fired on the main thread before anything moves
 * (NeoForge {@code PistonEvent.Pre}). {@code moved} are the blocks the piston will push or pull,
 * resolved the way the piston does. Cancelling stops the move and leaves every block, mod blocks
 * included, where it is. A piston with an unresolvable structure (it cannot move) reports an empty
 * list.
 */
public final class PistonMove {

    private final String worldKey;
    private final int x;
    private final int y;
    private final int z;
    private final String direction;
    private final boolean extending;
    private final List<BlockPos> moved;
    private boolean cancelled;

    public PistonMove(
            String worldKey,
            int x,
            int y,
            int z,
            String direction,
            boolean extending,
            List<BlockPos> moved) {
        this.worldKey = worldKey;
        this.x = x;
        this.y = y;
        this.z = z;
        this.direction = direction;
        this.extending = extending;
        this.moved = moved;
    }

    public String worldKey() {
        return worldKey;
    }

    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int z() {
        return z;
    }

    /** The direction the piston faces, lower case. */
    public String direction() {
        return direction;
    }

    public boolean extending() {
        return extending;
    }

    public List<BlockPos> moved() {
        return moved;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
