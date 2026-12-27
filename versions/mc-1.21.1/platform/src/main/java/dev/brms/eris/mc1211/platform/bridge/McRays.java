// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockHit;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.RayFluids;
import dev.brms.eris.bridge.Vec3d;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The block ray of ADR-066: {@code BlockGetter#clip}, except that it never loads a chunk. As
 * Paper's patched clip (build 133) it ends without a hit at the first chunk that is not loaded,
 * passes through air, asks the filter for every other block before its shapes, and takes the nearer
 * of the block and fluid hits.
 */
final class McRays {

    private McRays() {}

    static Optional<BlockHit> clip(
            McWorld world,
            ServerLevel level,
            Vec3d from,
            Vec3d to,
            RayFluids fluids,
            boolean collidersOnly,
            Predicate<BlockCoord> filter) {
        ClipContext context =
                new ClipContext(
                        new Vec3(from.x(), from.y(), from.z()),
                        new Vec3(to.x(), to.y(), to.z()),
                        collidersOnly ? ClipContext.Block.COLLIDER : ClipContext.Block.OUTLINE,
                        switch (fluids) {
                            case NEVER -> ClipContext.Fluid.NONE;
                            case SOURCE_ONLY -> ClipContext.Fluid.SOURCE_ONLY;
                            case ALWAYS -> ClipContext.Fluid.ANY;
                        },
                        CollisionContext.empty());
        // A null answer goes on to the next block, any other one ends the ray.
        return BlockGetter.traverseBlocks(
                context.getFrom(),
                context.getTo(),
                context,
                (ray, pos) -> {
                    if (level.isOutsideBuildHeight(pos)) {
                        return null;
                    }
                    LevelChunk chunk = world.loadedNow(level, pos.getX() >> 4, pos.getZ() >> 4);
                    if (chunk == null) {
                        return Optional.<BlockHit>empty();
                    }
                    BlockState state = chunk.getBlockState(pos);
                    if (state.isAir()
                            || (filter != null
                                    && !filter.test(
                                            new BlockCoord(pos.getX(), pos.getY(), pos.getZ())))) {
                        return null;
                    }
                    BlockHitResult hit = hit(level, ray, pos, state);
                    return hit == null ? null : Optional.of(of(hit));
                },
                ray -> Optional.<BlockHit>empty());
    }

    private static BlockHitResult hit(
            ServerLevel level, ClipContext ray, BlockPos pos, BlockState state) {
        Vec3 from = ray.getFrom();
        Vec3 to = ray.getTo();
        VoxelShape shape = ray.getBlockShape(state, level, pos);
        BlockHitResult block = level.clipWithInteractionOverride(from, to, pos, shape, state);
        FluidState fluid = state.getFluidState();
        BlockHitResult liquid = ray.getFluidShape(fluid, level, pos).clip(from, to, pos);
        double blockDistance =
                block == null ? Double.MAX_VALUE : from.distanceToSqr(block.getLocation());
        double liquidDistance =
                liquid == null ? Double.MAX_VALUE : from.distanceToSqr(liquid.getLocation());
        return blockDistance <= liquidDistance ? block : liquid;
    }

    private static BlockHit of(BlockHitResult hit) {
        BlockPos pos = hit.getBlockPos();
        Vec3 at = hit.getLocation();
        return new BlockHit(
                new BlockCoord(pos.getX(), pos.getY(), pos.getZ()),
                BlockSide.valueOf(hit.getDirection().name()),
                new Vec3d(at.x, at.y, at.z));
    }
}
