// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.compat;

import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.ModBreakSupport;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Target: the lambda of {@code CopycatBlock#onWrenched}, once a material is there to be taken.
 * Reason (ADR-067): a wrench click without sneaking gives the material back and posts no {@code
 * BreakEvent}; plugins are asked as for a break of the block. With drops switched off the copycat
 * goes as a whole.
 */
@Pseudo
@Mixin(
        targets = "com.simibubi.create.content.decoration.copycat.CopycatBlock",
        priority = ProtectionPriority.VALUE,
        remap = false)
abstract class CreateCopycatMaterialMixin {

    @Inject(
            method =
                    "lambda$onWrenched$0(Lnet/minecraft/world/item/context/UseOnContext;"
                            + "Lcom/simibubi/create/content/decoration/copycat/CopycatBlockEntity;)"
                            + "Lnet/minecraft/world/InteractionResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/context/UseOnContext;getPlayer()"
                                            + "Lnet/minecraft/world/entity/player/Player;",
                            ordinal = 0),
            cancellable = true,
            require = 0)
    private static void eris$material(
            CallbackInfoReturnable<InteractionResult> cir,
            @Local(argsOnly = true) UseOnContext context) {
        if (ModBreakSupport.refusedPart(
                context.getLevel(), context.getClickedPos(), context.getPlayer())) {
            cir.setReturnValue(InteractionResult.SUCCESS);
        }
    }
}
