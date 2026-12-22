// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.OrderProbe;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Test only: another mod's {@code @ModifyReturnValue} on the fluid placement hook method, at a
 * lower Mixin priority than the Eris fire hook. It records the state it receives and passes it on;
 * applied only with {@code eris.test.mixinProbe}.
 */
@Mixin(value = EventHooks.class, priority = 1)
abstract class OrderProbeFireReturnLowMixin {

    @ModifyReturnValue(method = "fireFluidPlaceBlockEvent", at = @At("RETURN"), require = 1)
    private static BlockState probe$returnLow(BlockState placed) {
        if (OrderProbe.FIRE_ARMED) {
            OrderProbe.TRACE.add("ReturnLow:" + placed.isAir());
        }
        return placed;
    }
}
