// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * The block walk of an entity's line of sight (ADR-066), without loading chunks: as Paper's {@code
 * Level#clipDirect} and its {@code BlockGetter#clip} (1.21.1 build 133) the walk ends without a hit
 * at a chunk that is not loaded. Fluids are seen through. Server thread only.
 */
final class McSight {

    /** Marks the end of a walk without a hit; never a hit point. */
    private static final Vec3 NONE = new Vec3(Double.NaN, Double.NaN, Double.NaN);

    private McSight() {}

    /**
     * Where the line first meets a block shape of the given kind, or {@code null} when nothing is
     * in the way.
     */
    static Vec3 firstBlock(
            ServerLevel level, Vec3 from, Vec3 to, Entity viewer, ClipContext.Block shape) {
        if (from.equals(to)) {
            return null;
        }
        CollisionContext context = CollisionContext.of(viewer);
        Vec3 hit =
                BlockGetter.traverseBlocks(
                        from,
                        to,
                        context,
                        (collision, pos) -> test(level, from, to, pos, shape, collision),
                        collision -> NONE);
        return hit == NONE ? null : hit;
    }

    /** The point met in this block; {@link #NONE} ends the walk; {@code null} goes on. */
    private static Vec3 test(
            ServerLevel level,
            Vec3 from,
            Vec3 to,
            BlockPos pos,
            ClipContext.Block shape,
            CollisionContext context) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) {
            return NONE;
        }
        BlockState state = chunk.getBlockState(pos);
        if (state.isAir()) {
            return null;
        }
        BlockHitResult hit =
                level.clipWithInteractionOverride(
                        from, to, pos, shape.get(state, level, pos, context), state);
        return hit == null ? null : hit.getLocation();
    }
}
