// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReceiver;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.bridge.Knockback;
import dev.brms.eris.mc1211.platform.BlastMixinSupport;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 B3: the knockback of a living entity and the causes the game's own callers know. */
@Mixin(value = LivingEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class LivingKnockbackMixin {

    /**
     * Target: the {@code knockback} of {@code LivingEntity#hurt}. Reason (ADR-071 B3): the
     * knockback event's cause and attacker; the receiver is unchanged.
     */
    @ModifyReceiver(
            method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/LivingEntity;knockback(DDD)V"),
            require = 1)
    private LivingEntity eris$hurtCause(
            LivingEntity target,
            double strength,
            double x,
            double z,
            @Local(argsOnly = true) DamageSource source) {
        if (BlastMixinSupport.push() != null) {
            Entity attacker = source.getEntity();
            BlastMixinSupport.note(
                    target,
                    attacker == null ? Knockback.Cause.DAMAGE : Knockback.Cause.ENTITY_ATTACK,
                    attacker);
        }
        return target;
    }

    /**
     * Target: the {@code knockback} of {@code LivingEntity#blockedByShield}: the blocker pushes its
     * attacker.
     */
    @ModifyReceiver(
            method = "blockedByShield",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/LivingEntity;knockback(DDD)V"),
            require = 1)
    private LivingEntity eris$shieldCause(
            LivingEntity target, double strength, double x, double z) {
        BlastMixinSupport.note(target, Knockback.Cause.SHIELD_BLOCK, (Entity) (Object) this);
        return target;
    }

    /**
     * Target: the result of NeoForge's {@code onLivingKnockBack} in {@code LivingEntity#knockback},
     * before a mod's refusal returns. Reason: the caller's note is taken here, by this knockback
     * only, whatever happens to it. No {@code @Inject} after the callers, which would allocate on
     * every hit.
     */
    @ModifyExpressionValue(
            method = "knockback(DDD)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/common/CommonHooks;onLivingKnockBack(Lnet/minecraft/world/entity/LivingEntity;FDD)Lnet/neoforged/neoforge/event/entity/living/LivingKnockBackEvent;"),
            require = 1)
    private LivingKnockBackEvent eris$takeNote(LivingKnockBackEvent event) {
        if (BlastMixinSupport.push() != null) {
            BlastMixinSupport.takeNote((LivingEntity) (Object) this);
        }
        return event;
    }

    /**
     * Target: the velocity write of {@code LivingEntity#knockback}, after NeoForge's event and the
     * entity's resistance. Reason: the knockback events show the change of velocity the game is
     * about to apply. A condition, not a wrapper: nothing is boxed on this hot path.
     */
    @WrapWithCondition(
            method = "knockback(DDD)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/LivingEntity;setDeltaMovement(DDD)V"),
            require = 1)
    private boolean eris$knockback(
            LivingEntity entity,
            double x,
            double y,
            double z,
            @Local(argsOnly = true, ordinal = 0) double strength) {
        BlastMixinSupport.Push handler = BlastMixinSupport.push();
        return handler == null || BlastMixinSupport.knockback(handler, entity, strength, x, y, z);
    }
}
