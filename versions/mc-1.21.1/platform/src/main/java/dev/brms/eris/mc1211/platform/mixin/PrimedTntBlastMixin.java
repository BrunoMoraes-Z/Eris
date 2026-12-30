// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.BlastMixinSupport;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** ADR-071 B3: {@code ExplosionPrimeEvent} of primed TNT, asked before the entity is discarded. */
@Mixin(value = PrimedTnt.class, priority = 500)
abstract class PrimedTntBlastMixin {

    // The answer of the tick in hand, between the discard and the explosion that follows it.
    @Unique private BlastMixinSupport.Blast eris$blast;
    @Unique private boolean eris$refused;

    /**
     * Target: the {@code discard} of {@code PrimedTnt#tick}, the first write of the explosion.
     * Reason: the question comes before it. A refused TNT is still discarded, as on Paper.
     */
    @Inject(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/item/PrimedTnt;discard()V"),
            require = 1)
    private void eris$prime(CallbackInfo ci) {
        BlastMixinSupport.Prime handler = BlastMixinSupport.prime();
        if (handler == null) {
            return;
        }
        PrimedTnt self = (PrimedTnt) (Object) this;
        if (self.level().isClientSide) {
            return;
        }
        eris$blast = BlastMixinSupport.prime(handler, self, 4.0F, false);
        eris$refused = eris$blast == null;
    }

    /** Target: the {@code explode} call of {@code tick}. Reason: a refused TNT does not explode. */
    @WrapWithCondition(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/item/PrimedTnt;explode()V"),
            require = 1)
    private boolean eris$mayExplode(PrimedTnt self) {
        boolean refused = eris$refused;
        eris$refused = false;
        return !refused;
    }

    /**
     * Target: the explosion of {@code PrimedTnt#explode}. Reason: the radius and fire of the event.
     */
    @WrapOperation(
            method = "explode",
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
            Operation<Explosion> original) {
        BlastMixinSupport.Blast answer = eris$blast;
        if (answer != null) {
            eris$blast = null;
            radius = answer.radiusOr(radius);
            fire = answer.fireOr(fire);
        }
        return original.call(level, entity, damage, calculator, x, y, z, radius, fire, interaction);
    }
}
