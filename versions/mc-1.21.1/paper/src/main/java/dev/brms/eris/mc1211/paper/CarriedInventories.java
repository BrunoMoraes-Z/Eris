// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import java.util.List;
import java.util.Optional;
import org.bukkit.entity.Entity;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/** The inventory a piglin or a villager carries (ADR-071 "Mob data"). */
final class CarriedInventories {

    private CarriedInventories() {}

    static Inventory of(ErisServer server, EntityBridge entity, Entity wrapper) {
        InventoryHolder holder = (InventoryHolder) wrapper;
        Optional<InventoryBridge> carried = ((LivingEntityBridge) entity).carriedInventory();
        return carried.isPresent()
                ? server.objects().inventory(carried.get(), holder)
                : server.objects().newInventory(new None(entity), holder);
    }

    /**
     * For a mob the platform gives no view of: no slot at all, so that reads are empty and an item
     * added stays with the plugin as a leftover instead of vanishing.
     */
    private record None(EntityBridge mob) implements InventoryBridge {

        @Override
        public int size() {
            return 0;
        }

        private static IndexOutOfBoundsException noSlot(int slot) {
            return new IndexOutOfBoundsException("No slot " + slot);
        }

        @Override
        public ItemSnapshot get(int slot) {
            throw noSlot(slot);
        }

        @Override
        public LiveStack live(int slot) {
            throw noSlot(slot);
        }

        @Override
        public LiveStack peekLive(int slot) {
            throw noSlot(slot);
        }

        @Override
        public void set(int slot, ItemSnapshot stack) {
            throw noSlot(slot);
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
            return Optional.of(mob);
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
            throw new UnsupportedOperationException("No carried inventory");
        }
    }
}
