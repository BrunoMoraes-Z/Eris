// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.compat;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.ModBreakSupport;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Target: {@code WrenchItem#onItemUseOnOther} of Create. Reason (ADR-067): a sneak click hands out
 * the drops of a hopper, rail or redstone part and then destroys it without drops, and no {@code
 * BreakEvent} is posted.
 */
@Pseudo
@Mixin(
        targets = "com.simibubi.create.content.equipment.wrench.WrenchItem",
        priority = ProtectionPriority.VALUE,
        remap = false)
abstract class CreateWrenchPickupMixin {

    @Inject(
            method =
                    "onItemUseOnOther(Lnet/minecraft/world/item/context/UseOnContext;)"
                            + "Lnet/minecraft/world/InteractionResult;",
            at = @At("HEAD"),
            cancellable = true,
            require = 0)
    private void eris$modbreak(
            UseOnContext context, CallbackInfoReturnable<InteractionResult> cir) {
        if (ModBreakSupport.refused(
                context.getLevel(), context.getClickedPos(), context.getPlayer())) {
            cir.setReturnValue(InteractionResult.SUCCESS);
        }
    }

    @WrapMethod(
            method =
                    "useOn(Lnet/minecraft/world/item/context/UseOnContext;)"
                            + "Lnet/minecraft/world/InteractionResult;",
            require = 0)
    private InteractionResult eris$wrench(
            UseOnContext context, Operation<InteractionResult> original) {
        ModBreakSupport.wrenching(context.getPlayer());
        try {
            return original.call(context);
        } finally {
            ModBreakSupport.wrenching(null);
        }
    }
}
