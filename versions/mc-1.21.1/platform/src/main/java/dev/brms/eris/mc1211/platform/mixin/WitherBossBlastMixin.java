// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.BlastMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 B3: {@code ExplosionPrimeEvent} of a wither that finished charging. */
@Mixin(value = WitherBoss.class, priority = ProtectionMixinPriority.VALUE)
abstract class WitherBossBlastMixin {

    /**
     * Target: the explosion of {@code WitherBoss#customServerAiStep}. Reason (ADR-071 B3): {@code
     * ExplosionPrimeEvent}; a refusal skips only the explosion, as on Paper. No mod wrapper runs
     * for a refused one (priority).
     */
    @WrapOperation(
            method = "customServerAiStep",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;explode(Lnet/minecraft/world/entity/Entity;DDDFZLnet/minecraft/world/level/Level$ExplosionInteraction;)Lnet/minecraft/world/level/Explosion;"),
            require = 1)
    private Explosion eris$prime(
            Level level,
            Entity entity,
            double x,
            double y,
            double z,
            float radius,
            boolean fire,
            Level.ExplosionInteraction interaction,
            Operation<Explosion> original) {
        BlastMixinSupport.Prime handler = BlastMixinSupport.prime();
        if (handler != null) {
            BlastMixinSupport.Blast answer =
                    BlastMixinSupport.prime(handler, (Entity) (Object) this, radius, fire);
            if (answer == null) {
                return null;
            }
            radius = answer.radiusOr(radius);
            fire = answer.fireOr(fire);
        }
        return original.call(level, entity, x, y, z, radius, fire, interaction);
    }
}
