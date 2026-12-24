// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.OrderProbe;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Test only: the form of L_Ender's Cataclysm 3.33 on the {@code heal} calls of {@code
 * FoodData#tick} whose receiver the Eris health hook notes: a {@code @WrapOperation} at the default
 * priority that scales the amount. While armed it can also swallow the call, as a mod might.
 * Applied only with {@code eris.test.mixinProbe}.
 */
@Mixin(FoodData.class)
abstract class OrderProbeHealMixin {

    @WrapOperation(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/player/Player;heal(F)V"),
            require = 1)
    private void probe$heal(Player player, float amount, Operation<Void> original) {
        if (!OrderProbe.HEAL_ARMED) {
            original.call(player, amount);
            return;
        }
        OrderProbe.TRACE.add("probeHeal");
        if (!OrderProbe.HEAL_SWALLOW) {
            original.call(player, amount * OrderProbe.HEAL_FACTOR);
        }
    }
}
