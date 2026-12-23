// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.HangingMixinSupport;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-039: damage about to destroy an end crystal ({@code EntityDamageEvent}). */
@Mixin(value = EndCrystal.class, priority = ProtectionMixinPriority.VALUE)
abstract class EndCrystalMixin {

    /**
     * Target: the {@code isInvulnerableTo} test of {@code EndCrystal#hurt}, which runs NeoForge's
     * invulnerability event, so a mod has already decided. Reason: answering "invulnerable" leaves
     * the crystal untouched and makes {@code hurt} return false, as Paper does.
     */
    @ModifyExpressionValue(
            method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/boss/enderdragon/EndCrystal;isInvulnerableTo(Lnet/minecraft/world/damagesource/DamageSource;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$crystalDamage(
            boolean invulnerable,
            @Local(argsOnly = true) DamageSource source,
            @Local(argsOnly = true) float amount) {
        HangingMixinSupport.Damage handler = HangingMixinSupport.damage();
        if (handler == null || invulnerable) {
            return invulnerable;
        }
        EndCrystal self = (EndCrystal) (Object) this;
        // The game's own tests that follow: nothing happens to a removed crystal or by the dragon.
        if (self.isRemoved() || source.getEntity() instanceof EnderDragon) {
            return false;
        }
        return HangingMixinSupport.damageRefused(handler, self, source, amount);
    }
}
