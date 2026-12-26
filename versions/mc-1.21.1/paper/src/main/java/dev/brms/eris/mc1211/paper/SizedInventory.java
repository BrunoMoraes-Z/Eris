// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The first {@code size} slots of a larger container, for a detached copy of a size the bridge
 * cannot make (a furnace's three slots).
 */
record SizedInventory(InventoryBridge backing, int size) implements InventoryBridge {

    private int checked(int slot) {
        return Objects.checkIndex(slot, size);
    }

    @Override
    public ItemSnapshot get(int slot) {
        return backing.get(checked(slot));
    }

    @Override
    public LiveStack live(int slot) {
        return backing.live(checked(slot));
    }

    @Override
    public LiveStack peekLive(int slot) {
        return backing.peekLive(checked(slot));
    }

    @Override
    public void set(int slot, ItemSnapshot stack) {
        backing.set(checked(slot), stack);
    }

    @Override
    public int maxStackSize() {
        return backing.maxStackSize();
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
        return backing.viewers();
    }

    @Override
    public void clear() {
        backing.clear();
    }

    /** None: the backing container has another size, and only the facade may ask for one. */
    @Override
    public Object nativeHandle() {
        return null;
    }
}
