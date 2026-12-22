// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.OrderProbe;
import net.minecraft.world.level.material.FlowingFluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Test only: another mod's {@code @ModifyExpressionValue} on the source count the Eris fluid hooks
 * change, at a lower Mixin priority. While armed it records the value it receives and answers "yes,
 * go on"; applied only with {@code eris.test.mixinProbe}.
 */
@Mixin(value = FlowingFluid.class, priority = 900)
abstract class OrderProbeSourceLowMixin {

    @ModifyExpressionValue(
            method = "spread",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/material/FlowingFluid;sourceNeighborCount(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)I"),
            require = 1)
    private int probe$sourceLow(int value) {
        if (!OrderProbe.FLUID_ARMED) {
            return value;
        }
        OrderProbe.TRACE.add("SourceLow:" + value);
        return 3;
    }
}
