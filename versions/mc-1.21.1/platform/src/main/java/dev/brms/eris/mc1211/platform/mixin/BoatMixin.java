// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.VehicleMixinSupport;
import net.minecraft.world.entity.vehicle.Boat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-062: a boat breaking because it fell ({@code VehicleDestroyEvent} without an attacker). */
@Mixin(value = Boat.class, priority = ProtectionMixinPriority.VALUE)
abstract class BoatMixin {

    /**
     * Target: the {@code isRemoved} test of {@code checkFallDamage}, before {@code kill} and the
     * drops. Reason: answering "already removed" keeps the boat, its rider and its contents.
     */
    @ModifyExpressionValue(
            method =
                    "checkFallDamage(DZLnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/vehicle/Boat;isRemoved()Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$boatFall(boolean removed) {
        VehicleMixinSupport.Destroy handler = VehicleMixinSupport.destroy();
        if (handler == null || removed) {
            return removed;
        }
        return VehicleMixinSupport.destroyRefused(handler, (Boat) (Object) this, null);
    }
}
