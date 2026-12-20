// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.util;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.LevelData;
import org.bukkit.craftbukkit.block.CraftBlockState;
import org.bukkit.craftbukkit.block.CraftBlockStates;

/**
 * A level that records the blocks written to it instead of changing the wrapped level: reads see
 * the recorded states first, {@link #updateList()} applies the snapshots to the real level. Plugins
 * (and FastAsyncWorldEdit's {@code FaweBlockStateListPopulator}) subclass it. Members, visibility
 * and constructor are those of Paper 1.21.1 build 133 ({@code javap}); the behaviour is written
 * from the documented contract of those members.
 *
 * <p>Known gap: block-entity states are not captured (ADR-022), so {@link #refreshTiles()} has
 * nothing to refresh and {@link #getBlockEntity(BlockPos)} reads the wrapped level.
 */
public class BlockStateListPopulator extends DummyGeneratorAccess {

    private final LevelAccessor world;
    private final Map<BlockPos, BlockState> dataMap = new HashMap<>();
    private final Map<BlockPos, BlockEntity> entityMap = new HashMap<>();
    private final LinkedHashMap<BlockPos, CraftBlockState> list;

    public BlockStateListPopulator(LevelAccessor world) {
        this(world, new LinkedHashMap<>());
    }

    private BlockStateListPopulator(
            LevelAccessor world, LinkedHashMap<BlockPos, CraftBlockState> list) {
        this.world = world;
        this.list = list;
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        BlockState state = dataMap.get(pos);
        return state != null ? state : world.getBlockState(pos);
    }

    /** The snapshot of the wrapped level at a position; a seam so tests need no running game. */
    CraftBlockState snapshot(BlockPos pos, int flags) {
        return CraftBlockStates.getBlockState(world, pos, flags);
    }

    @Override
    public FluidState getFluidState(BlockPos pos) {
        BlockState state = dataMap.get(pos);
        return state != null ? state.getFluidState() : world.getFluidState(pos);
    }

    @Override
    public BlockEntity getBlockEntity(BlockPos pos) {
        BlockEntity entity = entityMap.get(pos);
        return entity != null ? entity : world.getBlockEntity(pos);
    }

    @Override
    public boolean setBlock(BlockPos pos, BlockState state, int flags) {
        pos = pos.immutable();
        // The snapshot of the level as it is now, taken once per position.
        if (!list.containsKey(pos)) {
            list.put(pos, snapshot(pos, flags));
        } else {
            list.get(pos).setFlag(flags);
        }
        dataMap.put(pos, state);
        // The recorded snapshot must write the new state when it is applied.
        list.get(pos).setData(state);
        return true;
    }

    public ServerLevel getMinecraftWorld() {
        return ((ServerLevelAccessor) world).getLevel();
    }

    /** Reads the block entities of the recorded states again; none are captured (see class doc). */
    public void refreshTiles() {}

    /** Applies the recorded states to the wrapped level, in the order they were first written. */
    public void updateList() {
        for (CraftBlockState state : list.values()) {
            state.update(true);
        }
    }

    public Set<BlockPos> getBlocks() {
        return list.keySet();
    }

    public List<CraftBlockState> getList() {
        return new ArrayList<>(list.values());
    }

    public LevelAccessor getWorld() {
        return world;
    }

    @Override
    public int getMinBuildHeight() {
        return world.getMinBuildHeight();
    }

    @Override
    public int getHeight() {
        return world.getHeight();
    }

    @Override
    public boolean isStateAtPosition(BlockPos pos, Predicate<BlockState> predicate) {
        return predicate.test(getBlockState(pos));
    }

    @Override
    public boolean isFluidAtPosition(BlockPos pos, Predicate<FluidState> predicate) {
        return predicate.test(getFluidState(pos));
    }

    @Override
    public DimensionType dimensionType() {
        return world.dimensionType();
    }

    @Override
    public RegistryAccess registryAccess() {
        return world.registryAccess();
    }

    @Override
    public LevelData getLevelData() {
        return world.getLevelData();
    }

    @Override
    public long nextSubTickCount() {
        return world.nextSubTickCount();
    }

    @Override
    public <T extends BlockEntity> Optional<T> getBlockEntity(
            BlockPos pos, BlockEntityType<T> type) {
        return world.getBlockEntity(pos, type);
    }

    @Override
    public BlockPos getHeightmapPos(Heightmap.Types type, BlockPos pos) {
        return world.getHeightmapPos(type, pos);
    }

    @Override
    public int getHeight(Heightmap.Types type, int x, int z) {
        return world.getHeight(type, x, z);
    }

    @Override
    public int getRawBrightness(BlockPos pos, int darkening) {
        return world.getRawBrightness(pos, darkening);
    }

    @Override
    public int getBrightness(LightLayer layer, BlockPos pos) {
        return world.getBrightness(layer, pos);
    }
}
