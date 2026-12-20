// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;

/**
 * A player finished dragging the cursor stack across several slots (the game's quick-craft click
 * with header 2), fired on the main thread before the game distributes the stack. Cancelling makes
 * the platform end the drag without moving anything and resend the container and the cursor.
 *
 * @param player the player
 * @param top the container above the player inventory (the player's own when none is open)
 * @param rawSlots the menu slots touched, in the order the player added them
 * @param current the stacks in those slots now, same order
 * @param cursor the cursor stack
 * @param mode the drag mode: 0 split evenly, 1 one per slot, 2 a full stack per slot (creative)
 */
public final class InventoryDrag implements Vetoable {

    private final PlayerBridge player;
    private final InventoryBridge top;
    private final List<Integer> rawSlots;
    private final List<ItemSnapshot> current;
    private final ItemSnapshot cursor;
    private final int mode;
    private final boolean vetoed;
    private boolean cancelled;

    /**
     * Creates the payload for an event a mod cancelled when {@code vetoed} is true (ADR-028). A
     * vetoed payload starts cancelled; the platform discards whatever the plugins do to it.
     */
    public InventoryDrag(
            PlayerBridge player,
            InventoryBridge top,
            List<Integer> rawSlots,
            List<ItemSnapshot> current,
            ItemSnapshot cursor,
            int mode,
            boolean vetoed) {
        this.player = player;
        this.top = top;
        this.rawSlots = List.copyOf(rawSlots);
        this.current = List.copyOf(current);
        this.cursor = cursor;
        this.mode = mode;
        this.vetoed = vetoed;
        this.cancelled = vetoed;
    }

    /** Creates the payload for an event no mod cancelled ({@code vetoed = false}). */
    public InventoryDrag(
            PlayerBridge player,
            InventoryBridge top,
            List<Integer> rawSlots,
            List<ItemSnapshot> current,
            ItemSnapshot cursor,
            int mode) {
        this(player, top, rawSlots, current, cursor, mode, false);
    }

    public PlayerBridge player() {
        return player;
    }

    public InventoryBridge top() {
        return top;
    }

    public List<Integer> rawSlots() {
        return rawSlots;
    }

    public List<ItemSnapshot> current() {
        return current;
    }

    public ItemSnapshot cursor() {
        return cursor;
    }

    public int mode() {
        return mode;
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
