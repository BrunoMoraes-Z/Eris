// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.base.Preconditions;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedItem;
import org.bukkit.inventory.ItemStack;

/**
 * A dropped item (ADR-020): the stack it holds and its pickup delay. Owner, thrower, the unlimited
 * lifetime and the writes the bridge lacks throw a clear {@link UnsupportedOperationException}, so
 * that no loot protection reads "anyone"; some other reads answer ({@code NeutralReads}). Under the
 * CraftBukkit facade an item entity is {@code CraftItem}, which answers the same.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
final class ErisItemEntity extends UnsupportedItem {

    private final ErisServer server;
    private final EntityBridge bridge;

    ErisItemEntity(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
    }

    @Override
    public ItemStack getItemStack() {
        return server.items().entityStack(bridge);
    }

    @Override
    public void setItemStack(ItemStack stack) {
        Preconditions.checkArgument(stack != null, "ItemStack cannot be null");
        server.items().entityStack(bridge, stack);
    }

    @Override
    public int getPickupDelay() {
        return server.bridge().items().pickupDelay(bridge);
    }

    @Override
    public void setPickupDelay(int delay) {
        server.bridge().items().setPickupDelay(bridge, Math.min(delay, Short.MAX_VALUE));
    }

    /** As Paper: the delay 32767 is "never" (CraftItem#canPlayerPickup). */
    @Override
    public boolean canPlayerPickup() {
        return getPickupDelay() != Short.MAX_VALUE;
    }
}
