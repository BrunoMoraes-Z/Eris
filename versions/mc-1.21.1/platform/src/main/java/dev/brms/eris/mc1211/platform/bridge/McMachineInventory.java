// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/**
 * A container of a mod machine (ADR-040): reads answer copies, nothing is written and no game
 * object is handed out, so a plugin can neither take nor duplicate the machine's items. It is no
 * {@link McInventory}, which would let a player open it.
 */
final class McMachineInventory implements InventoryBridge {

    private final ErisGameBridge bridge;
    private final McMachine holder;
    private final Supplier<Container> source;
    private final String menuTypeKey;

    McMachineInventory(
            ErisGameBridge bridge,
            McMachine holder,
            Supplier<Container> source,
            String menuTypeKey) {
        this.bridge = bridge;
        this.holder = holder;
        this.source = source;
        this.menuTypeKey = menuTypeKey;
    }

    @Override
    public int size() {
        bridge.requireMainThread("inventory size");
        Container container = source.get();
        return container == null ? 0 : container.getContainerSize();
    }

    @Override
    public ItemSnapshot get(int slot) {
        bridge.requireMainThread("inventory get");
        Container container = source.get();
        return bridge.itemCodec()
                .snapshot(container == null ? ItemStack.EMPTY : container.getItem(slot));
    }

    @Override
    public LiveStack live(int slot) {
        return null;
    }

    @Override
    public LiveStack peekLive(int slot) {
        return null;
    }

    @Override
    public void set(int slot, ItemSnapshot stack) {}

    @Override
    public void clear() {}

    @Override
    public int maxStackSize() {
        bridge.requireMainThread("inventory max stack size");
        Container container = source.get();
        return container == null ? 64 : container.getMaxStackSize();
    }

    @Override
    public Optional<String> menuTypeKey() {
        return Optional.ofNullable(menuTypeKey);
    }

    @Override
    public Optional<EntityBridge> holderEntity() {
        return Optional.of(holder);
    }

    @Override
    public Optional<LocationRecord> holderBlock() {
        return Optional.empty();
    }

    @Override
    public List<PlayerBridge> viewers() {
        return new ArrayList<>();
    }

    @Override
    public Object nativeHandle() {
        return null;
    }
}
