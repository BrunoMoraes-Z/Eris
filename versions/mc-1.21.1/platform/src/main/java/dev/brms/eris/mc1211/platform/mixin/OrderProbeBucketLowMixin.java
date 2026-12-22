// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.OrderProbe;
import net.minecraft.world.item.BucketItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Test only: another mod's {@code @ModifyExpressionValue} on the bucket guard the Eris fluid hooks
 * change, at a lower Mixin priority. While armed it records the value it receives and answers "yes,
 * go on"; applied only with {@code eris.test.mixinProbe}.
 */
@Mixin(value = BucketItem.class, priority = 900)
abstract class OrderProbeBucketLowMixin {

    @ModifyExpressionValue(
            method = "use",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/player/Player;mayUseItemAt(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Lnet/minecraft/world/item/ItemStack;)Z"),
            require = 1)
    private boolean probe$bucketLow(boolean value) {
        if (!OrderProbe.FLUID_ARMED) {
            return value;
        }
        OrderProbe.TRACE.add("BucketLow:" + value);
        return true;
    }
}
