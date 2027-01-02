// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.mc1211.platform.AnimalMixinSupport;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** ADR-071 track E1: a player dyes a collar. */
@Mixin(value = Wolf.class, priority = ProtectionMixinPriority.VALUE)
abstract class WolfDyeMixin {

    /**
     * Target: before the new collar colour in {@code Wolf#mobInteract}. Reason: {@code
     * EntityDyeEvent} before the dye is used; a refusal answers failure, as on Paper.
     */
    @Inject(
            method =
                    "mobInteract(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/animal/Wolf;setCollarColor(Lnet/minecraft/world/item/DyeColor;)V"),
            cancellable = true,
            require = 1)
    private void eris$dye(
            Player player,
            InteractionHand hand,
            CallbackInfoReturnable<InteractionResult> cir,
            @Local DyeColor color,
            @Share("eris$color") LocalRef<DyeColor> chosen) {
        AnimalMixinSupport.Handler handler = AnimalMixinSupport.dye();
        if (handler == null) {
            return;
        }
        Wolf self = (Wolf) (Object) this;
        DyeColor answer = handler.dye(self, color, player, player.getItemInHand(hand));
        if (answer == null) {
            AnimalMixinSupport.resync(player, self);
            cir.setReturnValue(InteractionResult.FAIL);
            return;
        }
        chosen.set(answer);
    }

    /** Target: that colour. Reason: the colour a plugin set. */
    @WrapOperation(
            method =
                    "mobInteract(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/animal/Wolf;setCollarColor(Lnet/minecraft/world/item/DyeColor;)V"),
            require = 1)
    private void eris$color(
            Wolf self,
            DyeColor color,
            Operation<Void> original,
            @Share("eris$color") LocalRef<DyeColor> chosen) {
        original.call(self, chosen.get() == null ? color : chosen.get());
    }
}
