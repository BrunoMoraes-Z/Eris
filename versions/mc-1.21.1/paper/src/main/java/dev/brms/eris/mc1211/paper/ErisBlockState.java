// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.mc1211.paper.generated.UnsupportedBlockState;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Banner;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.plugin.Plugin;

/**
 * A snapshot of the block state at a position (ADR-022): the material and properties as they were
 * when {@code getState} ran, editable, written back by {@link #update}. Of the tile-entity state,
 * sign text, the pending loot of a container (ADR-022 Amendment E) and the persistent data of
 * signs, chests and hoppers (ADR-019 Amendment A) are captured; the other typed states throw a
 * clear error until a plugin needs them.
 */
@SuppressWarnings({"unchecked", "this-escape", "removal", "deprecation"})
public class ErisBlockState extends UnsupportedBlockState {

    private final ErisBlock block;
    private volatile ErisBlockData data;
    private final boolean placed;
    // The server of a detached state, which has no block to ask.
    private ErisServer server;

    public final void detachFrom(ErisServer owner) {
        this.server = owner;
    }

    /** The server of the state, of the block or of the item. */
    public final ErisServer stateServer() {
        return block == null ? server : block.erisServer();
    }

    // A copy of a state: its update writes no item.
    private boolean copied;

    protected ErisBlockState(ErisBlock block, ErisBlockData data, boolean placed) {
        this.block = block;
        this.data = data;
        this.placed = placed;
    }

    /** Whether this is the state of an item, which has no block. */
    public final boolean isDetached() {
        return block == null;
    }

    private ErisBlock requirePlaced() {
        if (block == null) {
            throw new IllegalStateException("The blockState must be placed to call this method");
        }
        return block;
    }

    @Override
    public Block getBlock() {
        return requirePlaced();
    }

    /** A copy, as Paper: changing it does not change the snapshot until it is set back. */
    @Override
    public BlockData getBlockData() {
        return data.unspecified();
    }

    @Override
    public void setBlockData(BlockData blockData) {
        if (blockData == null) {
            throw new IllegalArgumentException("blockData");
        }
        this.data = ErisBlockData.asErisData(blockData).unspecified();
    }

    @Override
    public Material getType() {
        return data.getMaterial();
    }

    @Override
    public void setType(Material type) {
        if (type == null || !type.isBlock()) {
            throw new IllegalArgumentException("Material must be a block!");
        }
        // Paper keeps the state, properties and all, when the type does not change.
        if (type != getType()) {
            this.data = ErisBlockData.asErisData(type.createBlockData()).unspecified();
        }
    }

    @Override
    public World getWorld() {
        return requirePlaced().getWorld();
    }

    @Override
    public int getX() {
        return block == null ? 0 : block.getX();
    }

    @Override
    public int getY() {
        return block == null ? 0 : block.getY();
    }

    @Override
    public int getZ() {
        return block == null ? 0 : block.getZ();
    }

    @Override
    public Location getLocation() {
        return block == null ? new Location(null, 0, 0, 0) : block.getLocation();
    }

    @Override
    public Location getLocation(Location loc) {
        if (block != null) {
            return block.getLocation(loc);
        }
        if (loc != null) {
            loc.setWorld(null);
            loc.set(0, 0, 0);
            loc.setYaw(0);
            loc.setPitch(0);
        }
        return loc;
    }

    @Override
    public org.bukkit.Chunk getChunk() {
        return requirePlaced().getChunk();
    }

    @Override
    public boolean isPlaced() {
        return placed;
    }

    @Override
    public boolean update() {
        return update(false);
    }

    @Override
    public boolean update(boolean force) {
        return update(force, true);
    }

    @Override
    public boolean update(boolean force, boolean applyPhysics) {
        if (!placed) {
            return true;
        }
        // Paper's CraftBlockState#update: unless forced, a block that changed type is left alone.
        if (!force && block.getType() != getType()) {
            return false;
        }
        SnapshotItems items = copied ? null : snapshotItems();
        // Another block, another block entity (McWorld#setBlockState, as Paper's setTypeAndData):
        // shulker colours are one family, and none of them keeps another's block entity.
        boolean replaced = !StateData.keyOf(this.block.stateString()).equals(data.blockKey());
        boolean stood = !replaced && items != null && SnapshotItems.stands(this.block);
        Carried carried = replaced ? carry(items == null) : null;
        block.setBlockData(data, applyPhysics);
        try {
            writeLoot();
            if (carried != null && carried.loot() != null && changedLoot() == null) {
                this.block.bridge().setBlockLoot(getX(), getY(), getZ(), carried.loot());
            }
        } finally {
            // A refused loot table must not lose the items or the plugin data of the same state.
            try {
                if (items != null) {
                    items.writeBack(this.block, stood);
                } else if (carried != null && carried.items() != null) {
                    carried.items().writeBack(this.block, false);
                }
            } finally {
                writeData();
                if (carried != null && carried.typed() != null) {
                    carried.typed().write(data.blockKey());
                }
                if (carried != null && carried.data() != null && carried.data().length > 0) {
                    this.block
                            .bridge()
                            .setBlockPersistentData(getX(), getY(), getZ(), carried.data());
                }
            }
        }
        return true;
    }

    /**
     * What the block entity {@code update} is about to replace holds, and the new one of the same
     * family must keep: the pending loot, the items when the state has none of its own, and the
     * persistent data for a live state, whose data is the block entity itself. Paper copies the
     * whole block entity there ({@code CraftBlockEntityState#applyTo}). Null when the families
     * differ, where Paper keeps nothing.
     */
    private Carried carry(boolean takeItems) {
        if (!block.erisServer().isPrimaryThread() || !StateData.sameKind(block, data.blockKey())) {
            return null;
        }
        int x = getX();
        int y = getY();
        int z = getZ();
        BlockLoot loot =
                block.bridge().blockLoot(x, y, z).filter(held -> held.table() != null).orElse(null);
        SnapshotItems items =
                takeItems
                        ? block.bridge()
                                .blockInventory(x, y, z, false)
                                .map(live ->
                                        SnapshotItems.take(
                                                block.erisServer().objects(),
                                                StateData.kindOf(data.blockKey()),
                                                live))
                                .orElse(null)
                        : null;
        StateData held = stateData();
        byte[] bytes =
                held != null && held.isLive()
                        ? block.bridge().blockPersistentData(x, y, z).orElse(null)
                        : null;
        EntityData typed = held != null && held.isLive() ? held.entity() : null;
        return new Carried(loot, items, bytes, typed == null ? null : typed.copy());
    }

    private record Carried(BlockLoot loot, SnapshotItems items, byte[] data, EntityData typed) {}

    /**
     * Writes the loot a plugin set, after the block. A block that holds no loot takes none, as
     * Paper applies a state only to a block entity of its kind. A table on a container that holds
     * items is refused (the game saves the table or the items) and reported; the block is written.
     */
    private void writeLoot() {
        BlockLoot loot = changedLoot();
        if (loot != null
                && !block.bridge().setBlockLoot(getX(), getY(), getZ(), loot)
                && loot.table() != null
                && block.bridge().blockLoot(getX(), getY(), getZ()).isPresent()) {
            throw Unsupported.method("Lootable#setLootTable on a container that holds items");
        }
    }

    /** The detached items of a container state, null while its snapshot was never asked for. */
    public SnapshotItems snapshotItems() {
        return null;
    }

    public void adoptSnapshotItems(SnapshotItems items) {}

    private void writeData() {
        StateData held = stateData();
        if (held != null) {
            held.write(data.blockKey());
        }
    }

    @Override
    public ErisBlockState copy() {
        StateData held = stateData();
        if (block == null) {
            ErisBlockState copy = ErisObjects.detachedState(data, held.copy(), server);
            copyBaseColor(copy);
            return copy;
        }
        ErisBlockState copy =
                block.erisServer()
                        .objects()
                        .blockState(
                                block,
                                data,
                                placed,
                                capturedLoot(),
                                changedLoot() != null,
                                held == null ? null : held.copy(),
                                false);
        // Paper's copy is not placed, so its update writes nothing; here it still writes the block
        // and its data as before, but never items.
        copy.copied = true;
        SnapshotItems items = snapshotItems();
        if (items != null) {
            copy.adoptSnapshotItems(items.copy());
        }
        copyBaseColor(copy);
        return copy;
    }

    // A banner's base colour is a field of the state, not of its tags.
    private void copyBaseColor(ErisBlockState copy) {
        if (this instanceof Banner from && copy instanceof Banner to) {
            to.setBaseColor(from.getBaseColor());
        }
    }

    /** The persistent data of a state that has a container; null for the others. */
    public StateData stateData() {
        return null;
    }

    /**
     * The loot value captured when the state was made, or {@code null} for a block that cannot hold
     * a loot table. A copy keeps it instead of reading the block again.
     */
    public BlockLoot capturedLoot() {
        return null;
    }

    /** The loot a plugin set on this state, which {@code update} writes; null when it set none. */
    public BlockLoot changedLoot() {
        return null;
    }

    @Override
    public boolean isCollidable() {
        return requirePlaced().isCollidable();
    }

    @Override
    public byte getLightLevel() {
        return requirePlaced().getLightLevel();
    }

    @Override
    public void setMetadata(String key, MetadataValue value) {
        requirePlaced().setMetadata(key, value);
    }

    @Override
    public List<MetadataValue> getMetadata(String key) {
        return requirePlaced().getMetadata(key);
    }

    @Override
    public boolean hasMetadata(String key) {
        return requirePlaced().hasMetadata(key);
    }

    @Override
    public void removeMetadata(String key, Plugin plugin) {
        requirePlaced().removeMetadata(key, plugin);
    }

    @Override
    public boolean equals(Object other) {
        if (block == null) {
            return this == other;
        }
        return other instanceof ErisBlockState state
                && block.equals(state.block)
                && state.data.equals(data);
    }

    @Override
    public int hashCode() {
        return block == null
                ? System.identityHashCode(this)
                : block.hashCode() * 31 + data.hashCode();
    }

    @Override
    public String toString() {
        return "CraftBlockState{pos="
                + getX()
                + ","
                + getY()
                + ","
                + getZ()
                + ",data="
                + data.state()
                + "}";
    }
}
