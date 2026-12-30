// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dev.brms.eris.mc1211.platform.BlastMixinSupport;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.MinecartTNT;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 B3: {@code ExplosionPrimeEvent} of a TNT minecart. The priority is high so that a
 * refusal, which answers no explosion, never reaches a mod's wrapper of the call.
 */
@Mixin(value = MinecartTNT.class, priority = ProtectionMixinPriority.VALUE)
abstract class MinecartTntBlastMixin {

    @Shadow private int fuse;

    /**
     * Target: the explosion of {@code MinecartTNT#explode}, its first write. Reason: a refused cart
     * stays and is no longer primed, as Paper.
     */
    @WrapOperation(
            method = "explode(Lnet/minecraft/world/damagesource/DamageSource;D)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;explode(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;Lnet/minecraft/world/level/ExplosionDamageCalculator;DDDFZLnet/minecraft/world/level/Level$ExplosionInteraction;)Lnet/minecraft/world/level/Explosion;"),
            require = 1)
    private Explosion eris$prime(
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
            @Share("refused") LocalBooleanRef refused) {
        BlastMixinSupport.Prime handler = BlastMixinSupport.prime();
        if (handler != null) {
            BlastMixinSupport.Blast answer =
                    BlastMixinSupport.prime(handler, (Entity) (Object) this, radius, fire);
            if (answer == null) {
                fuse = -1;
                refused.set(true);
                return null;
            }
            radius = answer.radiusOr(radius);
            fire = answer.fireOr(fire);
        }
        return original.call(level, entity, damage, calculator, x, y, z, radius, fire, interaction);
    }

    /** Target: the {@code discard} after the explosion. Reason: a refused cart is not removed. */
    @WrapWithCondition(
            method = "explode(Lnet/minecraft/world/damagesource/DamageSource;D)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/vehicle/MinecartTNT;discard()V"),
            require = 1)
    private boolean eris$mayDiscard(MinecartTNT self, @Share("refused") LocalBooleanRef refused) {
        return !refused.get();
    }
}
