// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Cancellable;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.ItemUseMixinSupport;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.NameTagItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-071 I4: {@code PlayerNameEntityEvent}. Target: the {@code isAlive} test of {@code
 * NameTagItem#interactLivingEntity}. Reason: asked before the name is set and the tag is used. An
 * unedited answer lets the game do the rest; an edited one is carried out here.
 */
@Mixin(value = NameTagItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class NameTagItemMixin {

    @WrapOperation(
            method = "interactLivingEntity",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/LivingEntity;isAlive()Z"),
            require = 1)
    private boolean eris$name(
            LivingEntity target,
            Operation<Boolean> original,
            @Local(argsOnly = true) ItemStack stack,
            @Local(argsOnly = true) Player player,
            @Local(argsOnly = true) InteractionHand hand,
            @Cancellable CallbackInfoReturnable<InteractionResult> ci) {
        boolean alive = original.call(target);
        ItemUseMixinSupport.Handler handler = ItemUseMixinSupport.naming(player);
        if (!alive || handler == null) {
            return alive;
        }
        ItemUseMixinSupport.Naming answer =
                handler.name(
                        (ServerPlayer) player,
                        hand,
                        stack,
                        target,
                        stack.get(DataComponents.CUSTOM_NAME));
        if (answer.refused()) {
            ci.setReturnValue(
                    ItemUseMixinSupport.left(player)
                            ? InteractionResult.CONSUME
                            : InteractionResult.PASS);
            return false;
        }
        if (!answer.edited()) {
            return true;
        }
        answer.entity().setCustomName(answer.name());
        if (answer.persistent() && answer.entity() instanceof Mob mob) {
            mob.setPersistenceRequired();
        }
        stack.shrink(1);
        ci.setReturnValue(InteractionResult.sidedSuccess(false));
        return false;
    }
}
