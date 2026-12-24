// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemEndpoint;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import java.util.List;
import java.util.Optional;

/**
 * The inventory of an end without a game container (ADR-039), such as a mod's machine that only
 * offers an item handler: no slots, but still a holder and a position for a protection plugin.
 *
 * @param end the block or entity; two of them are equal when they stand for the same one
 */
record NoSlotInventory(Object end) implements InventoryBridge {

    static NoSlotInventory of(ItemEndpoint endpoint) {
        return new NoSlotInventory(
                endpoint instanceof ItemEndpoint.Block block
                        ? block.at()
                        : ((ItemEndpoint.Entity) endpoint).entity().uuid());
    }

    @Override
    public int size() {
        return 0;
    }

    @Override
    public ItemSnapshot get(int slot) {
        throw new IndexOutOfBoundsException("This container has no slots: " + slot);
    }

    @Override
    public LiveStack live(int slot) {
        throw new IndexOutOfBoundsException("This container has no slots: " + slot);
    }

    @Override
    public LiveStack peekLive(int slot) {
        throw new IndexOutOfBoundsException("This container has no slots: " + slot);
    }

    @Override
    public void set(int slot, ItemSnapshot stack) {
        throw new IndexOutOfBoundsException("This container has no slots: " + slot);
    }

    @Override
    public int maxStackSize() {
        return 64;
    }

    @Override
    public Optional<String> menuTypeKey() {
        return Optional.empty();
    }

    @Override
    public Optional<EntityBridge> holderEntity() {
        return Optional.empty();
    }

    @Override
    public Optional<LocationRecord> holderBlock() {
        return Optional.empty();
    }

    @Override
    public List<PlayerBridge> viewers() {
        return List.of();
    }

    @Override
    public void clear() {}

    @Override
    public Object nativeHandle() {
        return null;
    }
}
