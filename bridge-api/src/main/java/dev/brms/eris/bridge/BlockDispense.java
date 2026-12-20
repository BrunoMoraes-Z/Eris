// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A dispenser or dropper is about to dispense an item, fired on the main thread before the
 * behaviour runs (ADR-027 section 6; Bukkit {@code BlockDispenseEvent}). Instances are confined to
 * the main thread.
 *
 * <p>Platform semantics, following Paper build 133 where it has a defined behaviour:
 *
 * <ul>
 *   <li>cancelled: the behaviour does not run, the stack is untouched, the default click and
 *       animation still play;
 *   <li>{@link #item()} of another type: the behaviour of that item dispenses it (the original
 *       stack stays the result);
 *   <li>{@link #item()} of the same type with other data or count, and {@link #velocity()}:
 *       honoured by projectile behaviours only, ignored by every other behaviour. Outside
 *       projectiles the initial velocity is the facing step vector and writes to it are ignored.
 * </ul>
 */
public final class BlockDispense {

    private final String worldKey;
    private final BlockCoord pos;
    private ItemSnapshot item;
    private Vec3d velocity;
    private boolean cancelled;

    public BlockDispense(String worldKey, BlockCoord pos, ItemSnapshot item, Vec3d velocity) {
        this.worldKey = worldKey;
        this.pos = pos;
        this.item = item;
        this.velocity = velocity;
    }

    /** The dimension key of the dispenser's world. */
    public String worldKey() {
        return worldKey;
    }

    /** The dispenser's position. */
    public BlockCoord pos() {
        return pos;
    }

    /** A count-1 copy of the item about to be dispensed. */
    public ItemSnapshot item() {
        return item;
    }

    /** Replaces the item to dispense. */
    public void setItem(ItemSnapshot item) {
        this.item = item;
    }

    /** The velocity the dispensed object starts with. */
    public Vec3d velocity() {
        return velocity;
    }

    /** Replaces the velocity (projectile behaviours only, see the class comment). */
    public void setVelocity(Vec3d velocity) {
        this.velocity = velocity;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
