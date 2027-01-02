// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Cancellable;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.WearMixinSupport;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.EnderpearlItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-071 track I2: a pearl its cooldown's handler emptied or moved. The game starts the cooldown
 * before it throws, so a handler can still take the pearl away.
 */
@Mixin(value = EnderpearlItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class EnderpearlWearMixin {

    /**
     * Target: the pearl joining the level. Reason: a pearl taken away must not fly. The stack is
     * the one that was in the hand when the use began.
     */
    @WrapWithCondition(
            method = "use",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$thrown(
            Level level,
            Entity pearl,
            @Local(argsOnly = true) Player thrower,
            @Local ItemStack stack) {
        return WearMixinSupport.cooldown() == null
                || WearMixinSupport.throwable(stack, thrower, true);
    }

    /**
     * Target: the consumption of the thrown pearl. Reason: a pearl that did not fly is not used up.
     * The use then ends with what the hand holds now, so the game does not write over it.
     */
    @WrapWithCondition(
            method = "use",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ItemStack;consume(ILnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private boolean eris$consumed(
            ItemStack stack,
            int amount,
            LivingEntity consumer,
            @Local(argsOnly = true) Player user,
            @Local(argsOnly = true) InteractionHand hand,
            @Cancellable CallbackInfoReturnable<InteractionResultHolder<ItemStack>> ci) {
        if (WearMixinSupport.cooldown() == null || WearMixinSupport.throwable(stack, user, true)) {
            return true;
        }
        ci.setReturnValue(InteractionResultHolder.success(user.getItemInHand(hand)));
        return false;
    }
}
