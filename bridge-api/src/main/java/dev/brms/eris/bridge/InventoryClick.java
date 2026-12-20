// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A player clicked in an open container, fired on the main thread before the game applies the
 * click. Cancelling makes the platform skip the click and resend the container to the player.
 */
public final class InventoryClick {

    private final PlayerBridge player;
    private final InventoryBridge top;
    private final int rawSlot;
    private final ClickKind click;
    private final int hotbarButton;
    private final ItemSnapshot cursor;
    private final ItemSnapshot clicked;
    private boolean cancelled;

    /**
     * @param player the clicking player
     * @param top the container above the player inventory (the player's own one when no other is
     *     open)
     * @param rawSlot the menu slot index; -999 for a click outside the window
     * @param click how the player clicked
     * @param hotbarButton the hotbar index for {@link ClickKind#NUMBER_KEY}, otherwise -1
     * @param cursor the stack on the cursor
     * @param clicked the stack in the clicked slot, empty for a click outside
     */
    public InventoryClick(
            PlayerBridge player,
            InventoryBridge top,
            int rawSlot,
            ClickKind click,
            int hotbarButton,
            ItemSnapshot cursor,
            ItemSnapshot clicked) {
        this.player = player;
        this.top = top;
        this.rawSlot = rawSlot;
        this.click = click;
        this.hotbarButton = hotbarButton;
        this.cursor = cursor;
        this.clicked = clicked;
    }

    public PlayerBridge player() {
        return player;
    }

    public InventoryBridge top() {
        return top;
    }

    public int rawSlot() {
        return rawSlot;
    }

    public ClickKind click() {
        return click;
    }

    public int hotbarButton() {
        return hotbarButton;
    }

    public ItemSnapshot cursor() {
        return cursor;
    }

    public ItemSnapshot clicked() {
        return clicked;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
