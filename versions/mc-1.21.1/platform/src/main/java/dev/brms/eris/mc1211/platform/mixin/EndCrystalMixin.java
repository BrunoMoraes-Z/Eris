// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.mc1211.platform.BlastMixinSupport;
import dev.brms.eris.mc1211.platform.HangingMixinSupport;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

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

    /**
     * Target: the {@code remove} of {@code EndCrystal#hurt}, its first own write (ADR-071 B3,
     * {@code ExplosionPrimeEvent}). Reason: a refused crystal stays and {@code hurt} returns false,
     * as Paper. A crystal taken by an explosion does not explode and is not asked about.
     */
    @Inject(
            method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/boss/enderdragon/EndCrystal;remove(Lnet/minecraft/world/entity/Entity$RemovalReason;)V"),
            cancellable = true,
            require = 1)
    private void eris$prime(
            DamageSource source,
            float amount,
            CallbackInfoReturnable<Boolean> cir,
            @Share("blast") LocalRef<BlastMixinSupport.Blast> blast) {
        BlastMixinSupport.Prime handler = BlastMixinSupport.prime();
        if (handler == null || source.is(DamageTypeTags.IS_EXPLOSION)) {
            return;
        }
        BlastMixinSupport.Blast answer =
                BlastMixinSupport.prime(handler, (EndCrystal) (Object) this, 6.0F, false);
        if (answer == null) {
            cir.setReturnValue(false);
        } else {
            blast.set(answer);
        }
    }

    /**
     * Target: the explosion of {@code EndCrystal#hurt}. Reason: the radius and fire of the event.
     */
    @WrapOperation(
            method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;explode(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;Lnet/minecraft/world/level/ExplosionDamageCalculator;DDDFZLnet/minecraft/world/level/Level$ExplosionInteraction;)Lnet/minecraft/world/level/Explosion;"),
            require = 1)
    private Explosion eris$edited(
            Level level,
            Entity entity,
            DamageSource damage,
            ExplosionDamageCalculator calculator,
            double x,
            double y,
            double z,
            float radius,
            boolean fire,
            Level.ExplosionInteraction interaction,
            Operation<Explosion> original,
            @Share("blast") LocalRef<BlastMixinSupport.Blast> blast) {
        BlastMixinSupport.Blast answer = blast.get();
        if (answer != null) {
            radius = answer.radiusOr(radius);
            fire = answer.fireOr(fire);
        }
        return original.call(level, entity, damage, calculator, x, y, z, radius, fire, interaction);
    }
}
