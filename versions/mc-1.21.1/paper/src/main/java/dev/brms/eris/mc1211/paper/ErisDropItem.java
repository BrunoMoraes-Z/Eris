// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.base.Preconditions;
import dev.brms.eris.mc1211.paper.generated.UnsupportedItem;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.ItemStack;

/**
 * One drop of a player's block break that the game has produced but not spawned yet, as the {@code
 * Item} a {@code BlockDropItemEvent} lists (ADR-031 Amendment B). On Paper these are item entities
 * that are not in the world; here the drop is only an index into the platform's list of captured
 * drops, so this class holds a stack and a few facts and nothing else. {@link #getItemStack()}
 * returns the one stack instance, so a plugin that changes it in place (as a CraftBukkit mirror
 * allows) is seen as well as one that calls {@link #setItemStack}; {@link #remove()} drops the item
 * from the break, and the other members answer or throw as those of the {@code Item} stub. It is
 * never valid and never in a world, as an unspawned item on Paper.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
final class ErisDropItem extends UnsupportedItem {

    private static final AtomicInteger IDS = new AtomicInteger(Integer.MIN_VALUE);

    private final ErisServer server;
    private final UUID id = UUID.randomUUID();
    private final int entityId = IDS.getAndIncrement();
    private final World world;
    private final double x;
    private final double y;
    private final double z;
    private ItemStack stack;
    private int pickupDelay = 10;
    private boolean removed;

    ErisDropItem(ErisServer server, World world, double x, double y, double z, ItemStack stack) {
        super(server, null);
        this.server = server;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.stack = stack;
    }

    /** The stack as the plugin left it. */
    ItemStack stack() {
        return stack;
    }

    /** Whether the plugin removed this drop through {@link #remove()}. */
    boolean removed() {
        return removed;
    }

    @Override
    public ItemStack getItemStack() {
        return stack;
    }

    @Override
    public void setItemStack(ItemStack stack) {
        Preconditions.checkArgument(stack != null, "ItemStack cannot be null");
        this.stack = stack;
    }

    @Override
    public int getPickupDelay() {
        return pickupDelay;
    }

    @Override
    public void setPickupDelay(int delay) {
        this.pickupDelay = Math.min(delay, Short.MAX_VALUE);
    }

    /** As Paper: the delay 32767 is "never" (CraftItem#canPlayerPickup). */
    @Override
    public boolean canPlayerPickup() {
        return getPickupDelay() != Short.MAX_VALUE;
    }

    @Override
    public void remove() {
        removed = true;
    }

    @Override
    public boolean isDead() {
        return removed;
    }

    @Override
    public boolean isValid() {
        return false;
    }

    @Override
    public boolean isInWorld() {
        return false;
    }

    @Override
    public UUID getUniqueId() {
        return id;
    }

    @Override
    public int getEntityId() {
        return entityId;
    }

    @Override
    public EntityType getType() {
        return EntityType.ITEM;
    }

    @Override
    public World getWorld() {
        return world;
    }

    @Override
    public Location getLocation() {
        return new Location(world, x, y, z);
    }

    @Override
    public Location getLocation(Location loc) {
        if (loc != null) {
            loc.setWorld(world);
            loc.setX(x);
            loc.setY(y);
            loc.setZ(z);
        }
        return loc;
    }

    @Override
    public double getX() {
        return x;
    }

    @Override
    public double getY() {
        return y;
    }

    @Override
    public double getZ() {
        return z;
    }

    @Override
    public boolean equals(Object other) {
        return this == other;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(this);
    }

    @Override
    public String toString() {
        return "CraftItem{itemStack=" + stack + "}";
    }
}
