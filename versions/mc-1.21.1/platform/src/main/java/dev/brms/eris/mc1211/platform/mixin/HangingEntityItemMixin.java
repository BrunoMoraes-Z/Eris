// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.HangingMixinSupport;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.item.HangingEntityItem;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-039: a player hanging a painting or an item frame ({@code HangingPlaceEvent}). No NeoForge
 * event exists for it.
 */
@Mixin(value = HangingEntityItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class HangingEntityItemMixin {

    /**
     * Target: the {@code survives} test of {@code HangingEntityItem#useOn}, before the sound, the
     * spawn and the item use. Reason: answering "no" is the game's own "cannot hang here".
     */
    @ModifyExpressionValue(
            method =
                    "useOn(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/decoration/HangingEntity;survives()Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$hangingPlace(
            boolean survives,
            @Local(argsOnly = true) UseOnContext context,
            @Local HangingEntity hanging) {
        HangingMixinSupport.Place handler = HangingMixinSupport.place();
        if (handler == null || !survives) {
            return survives;
        }
        return !HangingMixinSupport.placeRefused(handler, hanging, context);
    }
}
