// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A player touches an item entity whose pickup delay is over, fired on the main thread. NeoForge:
 * {@code ItemEntityPickupEvent.Pre}. Cancelling leaves the item on the ground.
 *
 * <p>Bukkit has three events here (ADR-067), asked in this order until one is cancelled: {@code
 * PlayerAttemptPickupItemEvent} always, then {@code PlayerPickupItemEvent} and {@code
 * EntityPickupItemEvent} only when {@link #fits()} is above 0. It does not fire while the item's
 * pickup delay runs, unless a mod forces the pickup. It does fire for an item reserved for another
 * player, as on Paper.
 */
public final class ItemPickup implements Vetoable {

    private final PlayerBridge player;
    private final EntityBridge itemEntity;
    private final ItemSnapshot stack;
    private final boolean vetoed;
    private final int fits;
    private boolean cancelled;
    private boolean flyAtPlayer;

    /**
     * Creates the payload for an event a mod cancelled when {@code vetoed} is true (ADR-028). A
     * vetoed payload starts cancelled; the platform discards whatever the plugins do to it.
     */
    public ItemPickup(
            PlayerBridge player, EntityBridge itemEntity, ItemSnapshot stack, boolean vetoed) {
        this(player, itemEntity, stack, stack == null ? 0 : stack.count(), vetoed);
    }

    /**
     * Creates the payload with the room the player has (ADR-067).
     *
     * @param fits how many items of the stack the player can take, 0 to the stack's count
     */
    public ItemPickup(
            PlayerBridge player,
            EntityBridge itemEntity,
            ItemSnapshot stack,
            int fits,
            boolean vetoed) {
        if (fits < 0 || (stack != null && fits > stack.count())) {
            throw new IllegalArgumentException("fits must be 0 to the stack's count: " + fits);
        }
        this.player = player;
        this.itemEntity = itemEntity;
        this.stack = stack;
        this.vetoed = vetoed;
        this.fits = fits;
        this.cancelled = vetoed;
        this.flyAtPlayer = !vetoed;
    }

    /** Creates the payload for an event no mod cancelled ({@code vetoed = false}). */
    public ItemPickup(PlayerBridge player, EntityBridge itemEntity, ItemSnapshot stack) {
        this(player, itemEntity, stack, false);
    }

    public PlayerBridge player() {
        return player;
    }

    public EntityBridge itemEntity() {
        return itemEntity;
    }

    public ItemSnapshot stack() {
        return stack;
    }

    /** How many items of the stack the player can take; 0 when there is no room. */
    public int fits() {
        return fits;
    }

    /** How many items stay on the ground after the pickup (Bukkit {@code getRemaining}). */
    public int remaining() {
        return stack.count() - fits;
    }

    /**
     * Whether the client shows the item flying to the player. A cancelled pickup may show it too:
     * the item then stays on the ground all the same.
     */
    public boolean flyAtPlayer() {
        return flyAtPlayer;
    }

    /** Call it after {@link #cancelled(boolean)}, which resets it. */
    public void flyAtPlayer(boolean flyAtPlayer) {
        this.flyAtPlayer = flyAtPlayer;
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

    /** Also sets {@link #flyAtPlayer()} to the opposite, as Bukkit's events do. */
    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
        this.flyAtPlayer = !cancelled;
    }
}
