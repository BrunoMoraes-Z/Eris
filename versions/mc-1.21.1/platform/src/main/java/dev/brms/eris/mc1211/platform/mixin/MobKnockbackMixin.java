// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.Knockback;
import dev.brms.eris.mc1211.platform.BlastMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the knockback of {@code Mob#doHurtTarget}. Reason (ADR-071 B3): its cause and attacker.
 */
@Mixin(value = Mob.class, priority = ProtectionMixinPriority.VALUE)
abstract class MobKnockbackMixin {

    @ModifyReceiver(
            method = "doHurtTarget",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/LivingEntity;knockback(DDD)V"),
            require = 1)
    private LivingEntity eris$mobCause(LivingEntity target, double strength, double x, double z) {
        BlastMixinSupport.note(target, Knockback.Cause.ENTITY_ATTACK, (Entity) (Object) this);
        return target;
    }
}
