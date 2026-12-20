// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.mc1211.paper.Unsupported;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Item;
import org.bukkit.inventory.ItemStack;

/**
 * A dropped item (ADR-020): a {@link CraftEntity} whose {@code getHandle()} is the live {@code
 * ItemEntity}, with the members the bridge supports (stack, pickup delay). The rest of {@code Item}
 * throws a clear {@link UnsupportedOperationException}.
 */
@SuppressWarnings({"deprecation", "removal", "unchecked"})
public class CraftItem extends CraftEntity implements Item {

    private final EntityBridge bridge;

    public CraftItem(CraftServer server, EntityBridge bridge) {
        super(server, bridge);
        this.bridge = bridge;
    }

    @Override
    public ItemStack getItemStack() {
        var items = server.items();
        return items.stack(
                items.bridge()
                        .entityItem(bridge)
                        .orElse(ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0)));
    }

    @Override
    public void setItemStack(ItemStack stack) {
        server.items().bridge().setEntityItem(bridge, server.items().snapshotOf(stack));
    }

    @Override
    public int getPickupDelay() {
        return server.items().bridge().pickupDelay(bridge);
    }

    @Override
    public void setPickupDelay(int delay) {
        server.items().bridge().setPickupDelay(bridge, Math.min(delay, Short.MAX_VALUE));
    }

    @Override
    public void setUnlimitedLifetime(boolean unlimited) {
        throw Unsupported.method("Item#setUnlimitedLifetime(boolean)");
    }

    @Override
    public boolean isUnlimitedLifetime() {
        throw Unsupported.method("Item#isUnlimitedLifetime()");
    }

    @Override
    public void setOwner(java.util.UUID owner) {
        throw Unsupported.method("Item#setOwner(UUID)");
    }

    @Override
    public java.util.UUID getOwner() {
        throw Unsupported.method("Item#getOwner()");
    }

    @Override
    public void setThrower(java.util.UUID thrower) {
        throw Unsupported.method("Item#setThrower(UUID)");
    }

    @Override
    public java.util.UUID getThrower() {
        throw Unsupported.method("Item#getThrower()");
    }

    @Override
    public boolean canMobPickup() {
        throw Unsupported.method("Item#canMobPickup()");
    }

    @Override
    public void setCanMobPickup(boolean canMobPickup) {
        throw Unsupported.method("Item#setCanMobPickup(boolean)");
    }

    @Override
    public boolean canPlayerPickup() {
        throw Unsupported.method("Item#canPlayerPickup()");
    }

    @Override
    public void setCanPlayerPickup(boolean canPlayerPickup) {
        throw Unsupported.method("Item#setCanPlayerPickup(boolean)");
    }

    @Override
    public boolean willAge() {
        throw Unsupported.method("Item#willAge()");
    }

    @Override
    public void setWillAge(boolean willAge) {
        throw Unsupported.method("Item#setWillAge(boolean)");
    }

    @Override
    public int getHealth() {
        throw Unsupported.method("Item#getHealth()");
    }

    @Override
    public void setHealth(int health) {
        throw Unsupported.method("Item#setHealth(int)");
    }

    @Override
    public net.kyori.adventure.util.TriState getFrictionState() {
        throw Unsupported.method("Frictional#getFrictionState()");
    }

    @Override
    public void setFrictionState(net.kyori.adventure.util.TriState state) {
        throw Unsupported.method("Frictional#setFrictionState(FrictionState)");
    }
}
