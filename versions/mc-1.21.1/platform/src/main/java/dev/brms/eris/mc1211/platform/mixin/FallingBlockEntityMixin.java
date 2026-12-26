// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.DirectionalPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-045 M2: a block starts to fall and lands ({@code EntityChangeBlockEvent}). NeoForge has no
 * event for either.
 */
@Mixin(value = FallingBlockEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class FallingBlockEntityMixin extends Entity {

    @Shadow private BlockState blockState;

    // Set between the two writes of fall(): a plugin refused this take-off.
    @Unique private boolean eris$refused;

    private FallingBlockEntityMixin(EntityType<?> type, Level level) {
        super(type, level);
    }

    /**
     * Target: the {@code setBlock} of {@code fall}, which takes the block away. Reason: the game's
     * only write before the falling block exists. Refused: the block stays.
     */
    @WrapWithCondition(
            method = "fall",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 1)
    private static boolean eris$takeOff(
            Level level,
            BlockPos pos,
            BlockState left,
            int flags,
            @Local FallingBlockEntity falling) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.change();
        if (handler != null
                && EntityWorldMixinSupport.changeRefused(handler, level, falling, pos, left)) {
            ((FallingBlockEntityMixin) (Object) falling).eris$refused = true;
            return false;
        }
        return true;
    }

    /** Target: the {@code addFreshEntity} of {@code fall}. Reason: a refused fall adds nothing. */
    @WrapWithCondition(
            method = "fall",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private static boolean eris$enter(Level level, Entity falling) {
        return !((FallingBlockEntityMixin) (Object) falling).eris$refused;
    }

    /**
     * Target: the read of {@code cancelDrop} in {@code tick}, right after the fall ends. Reason:
     * answering true discards the falling block without a drop. The "cannot survive here" branch
     * would drop an item, and a plugin that drops one itself (GriefPrevention) would duplicate it.
     * The game's own tests are repeated, so that only a block that would be placed is asked about.
     */
    @ModifyExpressionValue(
            method = "tick",
            at =
                    @At(
                            value = "FIELD",
                            target =
                                    "Lnet/minecraft/world/entity/item/FallingBlockEntity;cancelDrop:Z",
                            opcode = Opcodes.GETFIELD),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$land(
            boolean cancelDrop,
            @Local BlockPos pos,
            @Local BlockState replaced,
            @Local(ordinal = 0) boolean concrete,
            @Local(ordinal = 1) boolean hydrating) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.change();
        if (handler == null || cancelDrop) {
            return cancelDrop;
        }
        Level level = level();
        if (!replaced.canBeReplaced(
                        new DirectionalPlaceContext(
                                level, pos, Direction.DOWN, ItemStack.EMPTY, Direction.UP))
                || !blockState.canSurvive(level, pos)
                || FallingBlock.isFree(level.getBlockState(pos.below()))
                        && (!concrete || !hydrating)) {
            return false;
        }
        BlockState placed = blockState;
        if (placed.hasProperty(BlockStateProperties.WATERLOGGED)
                && level.getFluidState(pos).getType() == Fluids.WATER) {
            placed = placed.setValue(BlockStateProperties.WATERLOGGED, true);
        }
        return EntityWorldMixinSupport.changeRefused(handler, level, this, pos, placed);
    }
}
