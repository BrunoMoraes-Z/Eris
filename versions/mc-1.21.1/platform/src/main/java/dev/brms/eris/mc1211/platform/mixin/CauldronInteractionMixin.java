// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.FluidMixinSupport;
import dev.brms.eris.mc1211.platform.LevelChangeMixinSupport;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.cauldron.CauldronInteraction;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

/**
 * ADR-071: a bucket at a cauldron. The two static helpers are what the game's interactions and
 * those mods add call, and unlike the interaction lambdas their names are the same in every build.
 * Asked before the hand, the statistics or the block change: first {@code PlayerBucketFillEvent} or
 * {@code PlayerBucketEmptyEvent}, then {@code CauldronLevelChangeEvent}, in Paper's order. Paper
 * 1.21.1 fires no bucket event when powder snow goes in or out; Eris does (a deliberate difference,
 * ADR-071), so that a claim plugin can refuse a stranger. A refused level change answers success,
 * so the bucket is not then used on the world beside the cauldron; a cancelled bucket event passes
 * to the default interaction, as Paper, except for powder snow, whose bucket places a block when
 * used and therefore ends the click too.
 */
@Mixin(value = CauldronInteraction.class, priority = ProtectionMixinPriority.VALUE)
interface CauldronInteractionMixin {

    /** Target: {@code CauldronInteraction#fillBucket}. Reason: ask before the bucket is filled. */
    @WrapMethod(method = "fillBucket", require = 1)
    private static ItemInteractionResult eris$fillBucket(
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            ItemStack stack,
            ItemStack filled,
            Predicate<BlockState> canFill,
            SoundEvent sound,
            Operation<ItemInteractionResult> original) {
        if (FluidMixinSupport.bucket() != null && !level.isClientSide && canFill.test(state)) {
            ItemInteractionResult refused =
                    FluidMixinSupport.cauldronBucket(
                            level,
                            pos,
                            player,
                            hand,
                            stack,
                            filled.getItem(),
                            true,
                            state.is(Blocks.POWDER_SNOW_CAULDRON));
            if (refused != null) {
                return refused;
            }
        }
        LevelChangeMixinSupport.Cauldron handler = LevelChangeMixinSupport.cauldron();
        if (handler == null || level.isClientSide || !canFill.test(state)) {
            return original.call(state, level, pos, player, hand, stack, filled, canFill, sound);
        }
        BlockState empty = Blocks.CAULDRON.defaultBlockState();
        BlockState result =
                LevelChangeMixinSupport.cauldronUse(
                        handler,
                        level,
                        pos,
                        empty,
                        player,
                        hand,
                        stack,
                        LevelChangeMixinSupport.Reason.BUCKET_FILL);
        if (result == null) {
            return ItemInteractionResult.SUCCESS;
        }
        ItemInteractionResult done =
                original.call(state, level, pos, player, hand, stack, filled, canFill, sound);
        if (result != empty) {
            level.setBlockAndUpdate(pos, result);
        }
        return done;
    }

    /**
     * Target: {@code CauldronInteraction#emptyBucket}. Reason: ask before the bucket is emptied.
     */
    @WrapMethod(method = "emptyBucket", require = 1)
    private static ItemInteractionResult eris$emptyBucket(
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            ItemStack stack,
            BlockState filled,
            SoundEvent sound,
            Operation<ItemInteractionResult> original) {
        if (FluidMixinSupport.bucket() != null && !level.isClientSide) {
            ItemInteractionResult refused =
                    FluidMixinSupport.cauldronBucket(
                            level,
                            pos,
                            player,
                            hand,
                            stack,
                            Items.BUCKET,
                            false,
                            filled.is(Blocks.POWDER_SNOW_CAULDRON));
            if (refused != null) {
                return refused;
            }
        }
        LevelChangeMixinSupport.Cauldron handler = LevelChangeMixinSupport.cauldron();
        if (handler == null || level.isClientSide) {
            return original.call(level, pos, player, hand, stack, filled, sound);
        }
        BlockState result =
                LevelChangeMixinSupport.cauldronUse(
                        handler,
                        level,
                        pos,
                        filled,
                        player,
                        hand,
                        stack,
                        LevelChangeMixinSupport.Reason.BUCKET_EMPTY);
        return result == null
                ? ItemInteractionResult.SUCCESS
                : original.call(level, pos, player, hand, stack, result, sound);
    }
}
