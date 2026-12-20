// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.base.Preconditions;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.mc1211.paper.generated.UnsupportedItem;
import org.bukkit.inventory.ItemStack;

/**
 * A dropped item (ADR-020): the stack it holds and its pickup delay. Owner, thrower and the other
 * {@code Item} members throw a clear {@link UnsupportedOperationException}. Under the CraftBukkit
 * facade an item entity is this class too, so {@code getHandle()} is not offered for it yet.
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
        ItemSnapshot snapshot =
                server.bridge()
                        .items()
                        .entityItem(bridge)
                        .orElse(ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0));
        return server.items().stack(snapshot);
    }

    @Override
    public void setItemStack(ItemStack stack) {
        Preconditions.checkArgument(stack != null, "ItemStack cannot be null");
        server.bridge().items().setEntityItem(bridge, server.items().snapshotOf(stack));
    }

    @Override
    public int getPickupDelay() {
        return server.bridge().items().pickupDelay(bridge);
    }

    @Override
    public void setPickupDelay(int delay) {
        server.bridge().items().setPickupDelay(bridge, Math.min(delay, Short.MAX_VALUE));
    }
}
