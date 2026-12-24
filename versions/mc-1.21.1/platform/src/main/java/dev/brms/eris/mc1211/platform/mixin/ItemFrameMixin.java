// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.HangingMixinSupport;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.decoration.ItemFrame;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-039: a hit that would knock the item out of a frame ({@code EntityDamageEvent}). */
@Mixin(value = ItemFrame.class, priority = ProtectionMixinPriority.VALUE)
abstract class ItemFrameMixin {

    /**
     * Target: the client-side test inside the item branch of {@code ItemFrame#hurt}, the only read
     * of {@code isClientSide} in that method. Reason: answering "client" skips the drop while
     * {@code hurt} still returns true, so the attack of a refused click ends there.
     */
    @ModifyExpressionValue(
            method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at =
                    @At(
                            value = "FIELD",
                            target = "Lnet/minecraft/world/level/Level;isClientSide:Z",
                            opcode = Opcodes.GETFIELD),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$frameItem(
            boolean client,
            @Local(argsOnly = true) DamageSource source,
            @Local(argsOnly = true) float amount) {
        HangingMixinSupport.Damage handler = HangingMixinSupport.damage();
        if (handler == null || client) {
            return client;
        }
        return HangingMixinSupport.damageRefused(
                handler, (ItemFrame) (Object) this, source, amount);
    }
}
