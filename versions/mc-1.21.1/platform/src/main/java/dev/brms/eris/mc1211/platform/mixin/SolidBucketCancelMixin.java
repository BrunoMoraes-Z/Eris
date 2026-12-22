// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.FluidMixinSupport;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.neoforge.common.CommonHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-039: keeps the powder snow bucket whose placement a plugin refused. */
@Mixin(value = CommonHooks.class, priority = ProtectionMixinPriority.VALUE)
abstract class SolidBucketCancelMixin {

    /**
     * Target: the return of {@code CommonHooks#onPlaceItemIntoWorld}. Reason: see {@link
     * FluidMixinSupport#afterPlacement}. It changes nothing unless a plugin just refused the
     * placement, and never the result.
     */
    @ModifyReturnValue(
            method =
                    "onPlaceItemIntoWorld(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;",
            at = @At("RETURN"),
            require = 1)
    private static InteractionResult eris$keepSolidBucket(
            InteractionResult result, UseOnContext context) {
        FluidMixinSupport.afterPlacement(result, context);
        return result;
    }
}
