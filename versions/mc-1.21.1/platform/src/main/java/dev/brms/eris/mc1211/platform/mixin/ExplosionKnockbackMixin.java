// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.bridge.Knockback;
import dev.brms.eris.mc1211.platform.BlastMixinSupport;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 B3: the push of an explosion on a living entity. */
@Mixin(value = Explosion.class, priority = ProtectionMixinPriority.VALUE)
abstract class ExplosionKnockbackMixin {

    @Shadow @Final private Level level;
    @Shadow @Final private Entity source;
    @Shadow @Final private DamageSource damageSource;

    /**
     * Target: the result of NeoForge's {@code getExplosionKnockback} in {@code Explosion#explode},
     * after every mod; it feeds both the velocity and the packet of a player. Reason: the knockback
     * events. A refusal is no push. An explosion that pushes nothing asks nobody.
     */
    @ModifyExpressionValue(
            method = "explode()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/EventHooks;getExplosionKnockback(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/Explosion;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private Vec3 eris$knockback(Vec3 vector, @Local Entity entity) {
        BlastMixinSupport.Push handler = BlastMixinSupport.push();
        if (handler == null
                || !(entity instanceof LivingEntity)
                || vector.equals(Vec3.ZERO)
                || FireMixinSupport.serverLevel(level) == null) {
            return vector;
        }
        Entity cause = damageSource.getEntity();
        Vec3 answer =
                handler.push(
                        entity,
                        source,
                        cause != null ? cause : source,
                        Knockback.Cause.EXPLOSION,
                        vector.length(),
                        vector);
        return answer != null ? answer : Vec3.ZERO;
    }
}
