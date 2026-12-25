// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.GlowItemFrame;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.decoration.Painting;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The vanilla hanging entities a plugin spawns, faced the way Paper 1.21.1 faces them ({@code
 * CraftEntityTypes#createHanging}): the first side with a solid block or a diode, room for the box
 * and no other hanging entity in it. Without one they face north, as on Paper, and pop off later.
 * The leash knot has no face; mods' own types are not ours to orient.
 *
 * <p>One difference from Paper (ADR-039 section 5): a painting's side is tested with the box of the
 * smallest painting, one block. Paper tests 16 by 16 blocks, which near the ground rejects every
 * wall, so the painting pops off and drops an item that did not exist before.
 */
final class McHanging {
    // Paper's order of the sides searched for a support.
    private static final List<Direction> PAINTING_SUPPORTS =
            List.of(Direction.EAST, Direction.NORTH, Direction.WEST, Direction.SOUTH);
    private static final List<Direction> FRAME_SUPPORTS =
            List.of(
                    Direction.EAST,
                    Direction.NORTH,
                    Direction.WEST,
                    Direction.SOUTH,
                    Direction.UP,
                    Direction.DOWN);

    private McHanging() {}

    /** The entity, not yet in the world; null when {@code type} is not one of these. */
    static Entity create(ServerLevel level, EntityType<?> type, double x, double y, double z) {
        boolean frame = type == EntityType.ITEM_FRAME || type == EntityType.GLOW_ITEM_FRAME;
        if (!frame && type != EntityType.PAINTING) {
            return null;
        }
        BlockPos pos = BlockPos.containing(x, y, z);
        Direction support = support(level, pos, frame);
        // Paper's fallback side is south, so the entity faces north.
        Direction facing = (support == null ? Direction.SOUTH : support).getOpposite();
        if (type == EntityType.ITEM_FRAME) {
            return new ItemFrame(level, pos, facing);
        }
        if (type == EntityType.GLOW_ITEM_FRAME) {
            return new GlowItemFrame(level, pos, facing);
        }
        if (support != null) {
            // A random one of the largest variants that survive there.
            var fitting = Painting.create(level, pos, facing);
            if (fitting.isPresent()) {
                return fitting.get();
            }
        }
        Painting unfitted = EntityType.PAINTING.create(level);
        return unfitted == null ? null : new Painting(level, pos, facing, unfitted.getVariant());
    }

    @SuppressWarnings("deprecation") // BlockState#isSolid: what HangingEntity#survives asks
    private static Direction support(ServerLevel level, BlockPos pos, boolean frame) {
        for (Direction side : frame ? FRAME_SUPPORTS : PAINTING_SUPPORTS) {
            BlockState state = level.getBlockState(pos.relative(side));
            if (!state.isSolid() && !DiodeBlock.isDiode(state)) {
                continue;
            }
            AABB box = box(pos, side.getOpposite(), frame ? 0.75 : 1);
            if (level.noCollision(box)
                    && level.getEntities((Entity) null, box).stream()
                            .noneMatch(HangingEntity.class::isInstance)) {
                return side;
            }
        }
        return null;
    }

    /** The box of a frame, or of a one by one painting, on the wall behind {@code pos}. */
    private static AABB box(BlockPos pos, Direction facing, double span) {
        Vec3 center = Vec3.atCenterOf(pos).relative(facing, -0.46875);
        Direction.Axis axis = facing.getAxis();
        return AABB.ofSize(
                center,
                axis == Direction.Axis.X ? 0.0625 : span,
                axis == Direction.Axis.Y ? 0.0625 : span,
                axis == Direction.Axis.Z ? 0.0625 : span);
    }
}
