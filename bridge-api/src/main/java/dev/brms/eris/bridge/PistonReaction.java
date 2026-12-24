// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** How a block answers a piston ({@code PushReaction}), see {@link BlockBridge#pistonReaction}. */
public enum PistonReaction {
    /** Pushed and pulled. */
    NORMAL,
    /** Breaks when pushed. */
    DESTROY,
    /** Stops the piston. */
    BLOCK,
    /** Not affected; the game uses it for entities. */
    IGNORE,
    /** Pushed but not pulled. */
    PUSH_ONLY
}
