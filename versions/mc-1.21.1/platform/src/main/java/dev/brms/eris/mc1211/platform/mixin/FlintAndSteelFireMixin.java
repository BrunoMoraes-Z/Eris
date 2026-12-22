// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.bridge.BlockIgnite;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import net.minecraft.world.item.FlintAndSteelItem;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-039 fire: a player lighting a fire with a flint and steel fires {@code BlockIgniteEvent}
 * before the block and the item change; the {@code BlockPlaceEvent} of the same click follows from
 * NeoForge's placement event.
 */
@Mixin(value = FlintAndSteelItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class FlintAndSteelFireMixin {

    /**
     * Target: the {@code BaseFireBlock#canBePlacedAt} test of {@code FlintAndSteelItem#useOn}.
     * Reason: a refusal answers "cannot be placed", so the game fails the use and keeps the item.
     */
    @ModifyExpressionValue(
            method =
                    "useOn(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/BaseFireBlock;canBePlacedAt(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$ignite(boolean canPlace, @Local(argsOnly = true) UseOnContext context) {
        return canPlace && !FireMixinSupport.useRefused(context, BlockIgnite.Cause.FLINT_AND_STEEL);
    }
}
