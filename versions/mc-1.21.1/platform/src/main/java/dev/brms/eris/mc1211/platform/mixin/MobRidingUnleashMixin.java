// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.EntityUnleash;
import dev.brms.eris.mc1211.platform.LeashMixinSupport;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071: {@code EntityUnleashEvent} for a leashed mob that starts riding. */
@Mixin(value = Mob.class, priority = ProtectionMixinPriority.VALUE)
abstract class MobRidingUnleashMixin {

    @WrapOperation(
            method = "startRiding",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Mob;dropLeash(ZZ)V"),
            require = 1)
    private void eris$mounted(Mob mob, boolean send, boolean drop, Operation<Void> original) {
        LeashMixinSupport.Unleash handler = LeashMixinSupport.unleash();
        if (handler == null || !LeashMixinSupport.onServer(mob)) {
            original.call(mob, send, drop);
            return;
        }
        LeashMixinSupport.Outcome outcome =
                handler.unleash(mob, EntityUnleash.Reason.UNKNOWN, null, false, drop);
        if (outcome != LeashMixinSupport.Outcome.REFUSED) {
            original.call(mob, send, outcome == LeashMixinSupport.Outcome.DROP);
        }
    }
}
