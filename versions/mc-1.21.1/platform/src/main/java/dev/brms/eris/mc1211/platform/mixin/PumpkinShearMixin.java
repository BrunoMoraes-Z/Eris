// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Cancellable;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.mc1211.platform.ItemUseMixinSupport;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.PumpkinBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ItemAbility;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-071 I4: {@code PlayerShearBlockEvent} at a pumpkin. Target: {@code PumpkinBlock#useItemOn}.
 * Reason: asked at the shears test, before the pumpkin is carved or the seeds drop.
 */
@Mixin(value = PumpkinBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class PumpkinShearMixin {

    @WrapOperation(
            method = "useItemOn",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ItemStack;canPerformAction(Lnet/neoforged/neoforge/common/ItemAbility;)Z"),
            require = 1)
    private boolean eris$ask(
            ItemStack stack,
            ItemAbility ability,
            Operation<Boolean> original,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos,
            @Local(argsOnly = true) Player player,
            @Local(argsOnly = true) InteractionHand hand,
            @Share("eris$drops") LocalRef<List<ItemStack>> drops,
            @Cancellable CallbackInfoReturnable<ItemInteractionResult> ci) {
        boolean shears = original.call(stack, ability);
        ItemUseMixinSupport.Handler handler = ItemUseMixinSupport.shear(player);
        if (!shears || handler == null || level.isClientSide) {
            return shears;
        }
        ItemStack seeds = new ItemStack(Items.PUMPKIN_SEEDS, 4);
        List<ItemStack> answer = handler.shearBlock((ServerPlayer) player, hand, level, pos, seeds);
        if (answer == null) {
            ci.setReturnValue(
                    ItemUseMixinSupport.left(player)
                            ? ItemInteractionResult.CONSUME
                            : ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION);
            return false;
        }
        if (answer.size() != 1 || answer.get(0) != seeds) {
            drops.set(answer);
        }
        return true;
    }

    /** Reason: drop what a plugin set instead of the game's seeds, thrown as they are. */
    @WrapOperation(
            method = "useItemOn",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$drops(
            Level level,
            Entity seeds,
            Operation<Boolean> original,
            @Share("eris$drops") LocalRef<List<ItemStack>> drops) {
        List<ItemStack> edited = drops.get();
        if (edited == null) {
            return original.call(level, seeds);
        }
        Vec3 motion = seeds.getDeltaMovement();
        for (ItemStack stack : edited) {
            original.call(
                    level,
                    new ItemEntity(
                            level,
                            seeds.getX(),
                            seeds.getY(),
                            seeds.getZ(),
                            stack,
                            motion.x,
                            motion.y,
                            motion.z));
        }
        return true;
    }
}
