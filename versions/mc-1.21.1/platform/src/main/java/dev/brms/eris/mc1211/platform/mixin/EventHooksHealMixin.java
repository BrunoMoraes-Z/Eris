// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.PlayerStateMixinSupport;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code EventHooks#onLivingHeal}, the first statement of {@code LivingEntity#heal}. Reason
 * (ADR-043 section 3): the health regain event sees the amount after {@code LivingHealEvent} and
 * every mod, and a cancel is final. A mod's cancel (0) fires nothing. The event's construction is
 * where it takes the pending cause note, before a listener can heal something else.
 */
@Mixin(value = EventHooks.class, priority = ProtectionMixinPriority.VALUE)
abstract class EventHooksHealMixin {

    @ModifyExpressionValue(
            method = "onLivingHeal",
            at =
                    @At(
                            value = "NEW",
                            target =
                                    "(Lnet/minecraft/world/entity/LivingEntity;F)Lnet/neoforged/neoforge/event/entity/living/LivingHealEvent;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static LivingHealEvent eris$healAsked(LivingHealEvent event) {
        PlayerStateMixinSupport.Heals hook = PlayerStateMixinSupport.heals();
        if (hook != null) {
            PlayerStateMixinSupport.healAsked(hook, event);
        }
        return event;
    }

    @ModifyReturnValue(method = "onLivingHeal", at = @At("RETURN"), require = 1)
    private static float eris$regain(float amount, @Local LivingHealEvent event) {
        PlayerStateMixinSupport.Heals hook = PlayerStateMixinSupport.heals();
        return hook == null ? amount : PlayerStateMixinSupport.heal(hook, event, amount);
    }
}
