// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.EntityUnleash;
import dev.brms.eris.mc1211.platform.LeashMixinSupport;
import net.minecraft.world.entity.TamableAnimal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071: {@code EntityUnleashEvent} for a sitting pet left too far behind. */
@Mixin(value = TamableAnimal.class, priority = ProtectionMixinPriority.VALUE)
abstract class TamableAnimalUnleashMixin {

    @WrapOperation(
            method = "handleLeashAtDistance",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/TamableAnimal;dropLeash(ZZ)V"),
            require = 1)
    private void eris$tooFar(
            TamableAnimal pet, boolean send, boolean drop, Operation<Void> original) {
        LeashMixinSupport.Unleash handler = LeashMixinSupport.unleash();
        if (handler == null || !LeashMixinSupport.onServer(pet)) {
            original.call(pet, send, drop);
            return;
        }
        LeashMixinSupport.Outcome outcome =
                handler.unleash(pet, EntityUnleash.Reason.DISTANCE, null, false, drop);
        if (outcome != LeashMixinSupport.Outcome.REFUSED) {
            original.call(pet, send, outcome == LeashMixinSupport.Outcome.DROP);
        }
    }
}
