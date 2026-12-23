// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.HangingMixinSupport;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-039: damage an armor stand is about to react to ({@code EntityDamageEvent}). A stand never
 * reaches the living damage events. Damage that bypasses invulnerability ({@code /kill}, the void)
 * breaks a stand before this test and is not reported.
 */
@Mixin(value = ArmorStand.class, priority = ProtectionMixinPriority.VALUE)
abstract class ArmorStandMixin {

    @Shadow private boolean invisible;

    /**
     * Target: the {@code isInvulnerableTo} test of {@code ArmorStand#hurt}. Reason: answering
     * "invulnerable" is the game's own "no reaction", before the stand breaks, burns or shakes.
     */
    @ModifyExpressionValue(
            method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/decoration/ArmorStand;isInvulnerableTo(Lnet/minecraft/world/damagesource/DamageSource;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$standDamage(
            boolean invulnerable,
            @Local(argsOnly = true) DamageSource source,
            @Local(argsOnly = true) float amount) {
        HangingMixinSupport.Damage handler = HangingMixinSupport.damage();
        if (handler == null || invulnerable) {
            return invulnerable;
        }
        ArmorStand self = (ArmorStand) (Object) this;
        if (invisible || self.isMarker() || !eris$reactsTo(self, source)) {
            return false;
        }
        return HangingMixinSupport.damageRefused(handler, self, source, amount);
    }

    /** The tests of {@code ArmorStand#hurt} that follow the invulnerability one, in its order. */
    private static boolean eris$reactsTo(ArmorStand stand, DamageSource source) {
        if (source.is(DamageTypeTags.IS_EXPLOSION)
                || source.is(DamageTypeTags.IGNITES_ARMOR_STANDS)
                || source.is(DamageTypeTags.BURNS_ARMOR_STANDS) && stand.getHealth() > 0.5F) {
            return true;
        }
        if (!source.is(DamageTypeTags.CAN_BREAK_ARMOR_STAND)
                && !source.is(DamageTypeTags.ALWAYS_KILLS_ARMOR_STANDS)) {
            return false;
        }
        return !(source.getEntity() instanceof Player player) || player.getAbilities().mayBuild;
    }
}
