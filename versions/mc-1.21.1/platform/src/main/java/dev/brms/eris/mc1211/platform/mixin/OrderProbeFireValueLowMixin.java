// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.OrderProbe;
import net.minecraft.world.entity.projectile.SmallFireball;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Test only: another mod's {@code @ModifyExpressionValue} on the fireball's {@code isEmptyBlock},
 * at a lower Mixin priority than the Eris fire hook. It records the value it receives and passes it
 * on; applied only with {@code eris.test.mixinProbe}.
 */
@Mixin(value = SmallFireball.class, priority = 1)
abstract class OrderProbeFireValueLowMixin {

    @ModifyExpressionValue(
            method = "onHitBlock",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;isEmptyBlock(Lnet/minecraft/core/BlockPos;)Z"),
            require = 1)
    private boolean probe$valueLow(boolean empty) {
        if (OrderProbe.FIRE_ARMED) {
            OrderProbe.TRACE.add("ValueLow:" + empty);
        }
        return empty;
    }
}
