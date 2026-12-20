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
public final class BlockDispense implements Vetoable {

    private final String worldKey;
    private final BlockCoord pos;
    private ItemSnapshot item;
    private Vec3d velocity;
    private final boolean vetoed;
    private boolean cancelled;

    /**
     * Creates the payload for an event a mod cancelled when {@code vetoed} is true (ADR-028). A
     * vetoed payload starts cancelled; the platform discards whatever the plugins do to it.
     */
    public BlockDispense(
            String worldKey, BlockCoord pos, ItemSnapshot item, Vec3d velocity, boolean vetoed) {
        this.worldKey = worldKey;
        this.pos = pos;
        this.item = item;
        this.velocity = velocity;
        this.vetoed = vetoed;
        this.cancelled = vetoed;
    }

    /** Creates the payload for an event no mod cancelled ({@code vetoed = false}). */
    public BlockDispense(String worldKey, BlockCoord pos, ItemSnapshot item, Vec3d velocity) {
        this(worldKey, pos, item, velocity, false);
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

    public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
