// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import dev.brms.eris.mc1211.platform.WearMixinSupport;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 track I2: {@code EntityResurrectEvent}. Asked after NeoForge's {@code
 * LivingUseTotemEvent} and before the totem is consumed, so a totem a mod refused stays refused. A
 * mod that saves the entity from an injection of its own never reaches these sites.
 */
@Mixin(value = LivingEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class TotemUseMixin {

    private static final int MOD_REFUSED = 1;
    private static final int PLUGIN_REFUSED = 2;
    private static final int ASKED = 4;

    /**
     * Target: {@code onLivingUseTotem}. Reason: the totem is chosen and nothing has moved. Paper
     * asks once, so after a plugin's refusal the other hand is not looked at.
     */
    @WrapOperation(
            method = "checkTotemDeathProtection",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/common/CommonHooks;onLivingUseTotem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/damagesource/DamageSource;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/InteractionHand;)Z"),
            require = 1)
    private boolean eris$use(
            LivingEntity entity,
            DamageSource source,
            ItemStack totem,
            InteractionHand hand,
            Operation<Boolean> original,
            @Share("eris$totem") LocalIntRef state) {
        WearMixinSupport.Totem handler = WearMixinSupport.totem();
        if (handler == null) {
            return original.call(entity, source, totem, hand);
        }
        if ((state.get() & PLUGIN_REFUSED) != 0) {
            return false;
        }
        if (!original.call(entity, source, totem, hand)) {
            state.set(state.get() | MOD_REFUSED);
            return false;
        }
        if (!handler.allowed(entity, hand == InteractionHand.OFF_HAND)) {
            state.set(state.get() | PLUGIN_REFUSED);
            return false;
        }
        state.set(state.get() | ASKED);
        return true;
    }

    /**
     * Target: every return of the totem check, which every death passes. Reason: a handler that
     * kicked the player saved it with its inventory; NeoForge's {@code die} would drop that
     * inventory too (Paper's returns for a removed player).
     */
    @ModifyReturnValue(method = "checkTotemDeathProtection", at = @At("RETURN"), require = 1)
    private boolean eris$gone(boolean saved) {
        return saved
                || WearMixinSupport.listening()
                        && WearMixinSupport.gone((LivingEntity) (Object) this);
    }

    /**
     * Target: the end of the totem check (not the early return for a source that bypasses it).
     * Reason: Paper asks, already cancelled, about a death without a totem.
     */
    @ModifyReturnValue(method = "checkTotemDeathProtection", at = @At("TAIL"), require = 1)
    private boolean eris$without(boolean saved, @Share("eris$totem") LocalIntRef state) {
        WearMixinSupport.Totem handler = WearMixinSupport.totem();
        if (saved || handler == null || state.get() != 0) {
            return saved;
        }
        return handler.revived((LivingEntity) (Object) this);
    }
}
