// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.FluidMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-039: a player filling or emptying a bucket ({@code PlayerBucketFillEvent}, {@code
 * PlayerBucketEmptyEvent}). No NeoForge event exists. Mod buckets that extend the game's bucket
 * item and call its {@code use} are covered; cauldrons are asked in {@link
 * CauldronInteractionMixin}, and milking and mod tanks do not come through here.
 */
@Mixin(value = BucketItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class BucketItemMixin {

    @Shadow @Final public Fluid content;

    @Shadow
    protected abstract boolean canBlockContainFluid(
            Player player, Level level, net.minecraft.core.BlockPos pos, BlockState state);

    /**
     * Target: the {@code mayUseItemAt} test of {@code BucketItem#use}, the last guard before either
     * branch. Reason: answering "no" is the game's own "fail" before anything changed.
     */
    @ModifyExpressionValue(
            method =
                    "use(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResultHolder;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/player/Player;mayUseItemAt(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Lnet/minecraft/world/item/ItemStack;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$bucket(
            boolean allowed,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) Player player,
            @Local(argsOnly = true) InteractionHand hand,
            @Local BlockHitResult hit) {
        FluidMixinSupport.Bucket handler = FluidMixinSupport.bucket();
        if (handler == null
                || !allowed
                || !(player instanceof ServerPlayer real)
                || player instanceof FakePlayer) {
            return allowed;
        }
        // The bucket's own, overridable test of the clicked block, as the game is about to ask it.
        boolean clickedHoldsIt =
                content != Fluids.EMPTY
                        && canBlockContainFluid(
                                player,
                                level,
                                hit.getBlockPos(),
                                level.getBlockState(hit.getBlockPos()));
        return !FluidMixinSupport.bucketRefused(handler, real, level, hand, hit, clickedHoldsIt);
    }
}
