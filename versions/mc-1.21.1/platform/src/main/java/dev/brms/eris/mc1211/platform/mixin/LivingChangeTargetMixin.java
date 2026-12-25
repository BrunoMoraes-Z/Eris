// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-052 mob targets ({@code EntityTargetLivingEntityEvent}). */
@Mixin(value = CommonHooks.class, priority = ProtectionMixinPriority.VALUE)
abstract class LivingChangeTargetMixin {

    /**
     * Target: the return of {@code CommonHooks#onLivingChangeTarget}, after every mod listener.
     * Reason: plugins decide last, and the game reads the event right after.
     */
    @ModifyReturnValue(
            method =
                    "onLivingChangeTarget(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/LivingEntity;Lnet/neoforged/neoforge/event/entity/living/LivingChangeTargetEvent$ILivingTargetType;)Lnet/neoforged/neoforge/event/entity/living/LivingChangeTargetEvent;",
            at = @At("RETURN"),
            require = 1)
    private static LivingChangeTargetEvent eris$target(LivingChangeTargetEvent event) {
        TargetMixinSupport.Handler handler = TargetMixinSupport.handler();
        if (handler != null) {
            handler.decide(event);
        }
        return event;
    }
}
