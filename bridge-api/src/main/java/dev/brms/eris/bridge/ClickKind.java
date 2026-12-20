// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** How a player clicked in a container (the game's {@code ClickType} plus the button), ADR-020. */
public enum ClickKind {
    LEFT,
    RIGHT,
    SHIFT_LEFT,
    SHIFT_RIGHT,
    MIDDLE,
    DOUBLE_CLICK,
    DROP,
    CONTROL_DROP,
    NUMBER_KEY,
    SWAP_OFFHAND,
    CREATIVE,
    /** A click outside the window with the left button. */
    WINDOW_BORDER_LEFT,
    /** A click outside the window with the right button. */
    WINDOW_BORDER_RIGHT,
    /** A drag across slots; the binding reports it as a click on the first slot. */
    DRAG,
    UNKNOWN
}
