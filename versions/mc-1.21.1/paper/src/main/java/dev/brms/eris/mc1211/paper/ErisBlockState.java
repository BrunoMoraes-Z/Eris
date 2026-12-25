// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.mc1211.paper.generated.UnsupportedBlockState;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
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

    protected ErisBlockState(ErisBlock block, ErisBlockData data, boolean placed) {
        this.block = block;
        this.data = data;
        this.placed = placed;
    }

    @Override
    public Block getBlock() {
        return block;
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
        return block.getWorld();
    }

    @Override
    public int getX() {
        return block.getX();
    }

    @Override
    public int getY() {
        return block.getY();
    }

    @Override
    public int getZ() {
        return block.getZ();
    }

    @Override
    public Location getLocation() {
        return block.getLocation();
    }

    @Override
    public Location getLocation(Location loc) {
        return block.getLocation(loc);
    }

    @Override
    public org.bukkit.Chunk getChunk() {
        return block.getChunk();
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
        block.setBlockData(data, applyPhysics);
        try {
            writeLoot();
        } finally {
            // A refused loot table must not lose the plugin data of the same state.
            writeData();
        }
        return true;
    }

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

    private void writeData() {
        StateData held = stateData();
        if (held != null) {
            held.write(getType());
        }
    }

    @Override
    public ErisBlockState copy() {
        StateData held = stateData();
        return block.erisServer()
                .objects()
                .blockState(
                        block,
                        data,
                        placed,
                        capturedLoot(),
                        changedLoot() != null,
                        held == null ? null : held.copy());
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
        return block.isCollidable();
    }

    @Override
    public byte getLightLevel() {
        return block.getLightLevel();
    }

    @Override
    public void setMetadata(String key, MetadataValue value) {
        block.setMetadata(key, value);
    }

    @Override
    public List<MetadataValue> getMetadata(String key) {
        return block.getMetadata(key);
    }

    @Override
    public boolean hasMetadata(String key) {
        return block.hasMetadata(key);
    }

    @Override
    public void removeMetadata(String key, Plugin plugin) {
        block.removeMetadata(key, plugin);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ErisBlockState state
                && state.block.equals(block)
                && state.data.equals(data);
    }

    @Override
    public int hashCode() {
        return block.hashCode() * 31 + data.hashCode();
    }

    @Override
    public String toString() {
        return "CraftBlockState{pos="
                + block.getX()
                + ","
                + block.getY()
                + ","
                + block.getZ()
                + ",data="
                + data.state()
                + "}";
    }
}
