// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedContainer;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

/**
 * A vanilla container state (ADR-063). {@code getInventory} is the live inventory of the block, as
 * on Paper for a placed state. The state holds the items its block had when it was made; {@code
 * getSnapshotInventory} is a detached copy of them. {@code update} writes the slots the plugin
 * changed, or all of them onto a container it had to place again. Lock and custom name are not
 * implemented.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public abstract class ErisContainerBlockState extends UnsupportedContainer {

    private volatile InventoryHolder holder = this;
    private volatile SnapshotItems snapshotItems;

    protected ErisContainerBlockState(
            ErisBlock block, ErisBlockData data, boolean placed, StateData pluginData) {
        super(block, data, placed, pluginData);
    }

    /** The object plugins hold when this one only does the work for it (the CraftBukkit facade). */
    public void adoptedBy(InventoryHolder outer) {
        this.holder = outer;
    }

    protected final InventoryHolder holder() {
        return holder;
    }

    @Override
    public SnapshotItems snapshotItems() {
        return snapshotItems;
    }

    @Override
    public void adoptSnapshotItems(SnapshotItems items) {
        this.snapshotItems = items;
    }

    /** The live inventory of the block. */
    protected final Inventory liveInventory() {
        requireBlock();
        return Containers.of(this, holder, Containers.typeOf(getType()));
    }

    /**
     * Takes the items of the block, when the state is made on the server thread. A state made
     * elsewhere takes them when the snapshot inventory is first asked for.
     */
    final void capture() {
        ErisBlock block = (ErisBlock) getBlock();
        ownSlots()
                .ifPresent(live ->
                        snapshotItems =
                                SnapshotItems.take(
                                        block.erisServer().objects(),
                                        StateData.kindOf(getType().getKey().toString()),
                                        live));
    }

    /**
     * The snapshot inventory: a detached copy of this block's slots. A live state ({@code
     * getState(false)}) answers the block's own slots, as Paper's state without a snapshot.
     */
    protected final Inventory detachedInventory() {
        ErisBlock block = (ErisBlock) getBlock();
        InventoryBridge slots;
        if (stateData().isLive()) {
            slots = ownSlots().orElseThrow(this::gone);
        } else {
            if (snapshotItems == null) {
                capture();
            }
            SnapshotItems items = snapshotItems;
            if (items == null) {
                throw gone();
            }
            slots = items.bridge();
        }
        return block.erisServer()
                .objects()
                .newInventory(
                        slots,
                        new Containers.StateHolder(
                                holder, Containers.typeOf(getType()), block.getLocation()));
    }

    /** The slots of the block itself (one half of a double chest), if it is still this kind. */
    final java.util.Optional<InventoryBridge> ownSlots() {
        ErisBlock block = (ErisBlock) getBlock();
        if (!StateData.sameKind(block, getType())) {
            return java.util.Optional.empty();
        }
        return block.bridge().blockInventory(getX(), getY(), getZ(), false);
    }

    final void requireBlock() {
        if (!StateData.sameKind((ErisBlock) getBlock(), getType())) {
            throw gone();
        }
    }

    final IllegalStateException gone() {
        return new IllegalStateException(
                "There is no " + getType() + " at " + getBlock().getLocation());
    }
}
