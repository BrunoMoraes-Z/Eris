// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.OrderProbe;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Test only: stands in for a mod wrapping {@code ServerPlayer#changeDimension} at Mixin priority 1,
 * to show how the ADR-030 gate nests against it. Applied only with {@code eris.test.mixinProbe}.
 */
@Mixin(value = ServerPlayer.class, priority = 1)
abstract class OrderProbeDimensionLowMixin {

    @WrapMethod(
            method =
                    "changeDimension(Lnet/minecraft/world/level/portal/DimensionTransition;)Lnet/minecraft/world/entity/Entity;",
            require = 1)
    private Entity probe$dimensionLow(DimensionTransition transition, Operation<Entity> original) {
        OrderProbe.TRACE.add("DimLow:enter");
        Entity result = original.call(transition);
        OrderProbe.TRACE.add("DimLow:exit");
        return result;
    }
}
