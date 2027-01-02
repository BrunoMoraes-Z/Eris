// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Cancellable;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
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
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-071 track I2: a pearl its cooldown's handler emptied or moved. The game starts the cooldown
 * before it throws, so a handler can still take the pearl away.
 */
@Mixin(value = EnderpearlItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class EnderpearlWearMixin {

    /**
     * Target: the start of the use. Reason: the size of the stack, noted only when a plugin will be
     * asked, so that a handler which unregisters itself is still checked.
     */
    @Inject(method = "use", at = @At("HEAD"), require = 1)
    private void eris$asked(
            Level level,
            Player player,
            InteractionHand hand,
            CallbackInfoReturnable<InteractionResultHolder<ItemStack>> ci,
            @Share("eris$pearls") LocalIntRef pearls) {
        if (WearMixinSupport.cooldown() != null) {
            pearls.set(player.getItemInHand(hand).getCount());
        }
    }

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
            @Local(argsOnly = true) InteractionHand hand,
            @Local ItemStack stack,
            @Share("eris$pearls") LocalIntRef pearls) {
        return pearls.get() == 0
                || WearMixinSupport.pearlSource(stack, thrower, hand, pearls.get()) != null;
    }

    /**
     * Target: the consumption of the thrown pearl. Reason: a pearl that did not fly is not used up,
     * and one thrown after a handler put an equal stack into the hand comes out of that stack. A
     * throw a plugin lets the player keep never reaches here.
     */
    @WrapOperation(
            method = "use",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ItemStack;consume(ILnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private void eris$consumed(
            ItemStack stack,
            int amount,
            LivingEntity consumer,
            Operation<Void> original,
            @Local(argsOnly = true) Player user,
            @Local(argsOnly = true) InteractionHand hand,
            @Share("eris$pearls") LocalIntRef pearls,
            @Cancellable CallbackInfoReturnable<InteractionResultHolder<ItemStack>> ci) {
        if (pearls.get() == 0) {
            original.call(stack, amount, consumer);
            return;
        }
        ItemStack source = WearMixinSupport.pearlSource(stack, user, hand, pearls.get());
        if (source != null) {
            original.call(source, amount, consumer);
        }
        // The use ends with what the hand holds, so that the game does not write over it.
        if (source != stack) {
            ci.setReturnValue(InteractionResultHolder.success(user.getItemInHand(hand)));
        }
    }
}
