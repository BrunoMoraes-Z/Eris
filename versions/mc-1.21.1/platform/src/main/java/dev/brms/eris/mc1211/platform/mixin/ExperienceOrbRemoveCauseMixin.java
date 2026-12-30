// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.EntityDiscard;
import dev.brms.eris.mc1211.platform.EntityLifeSupport;
import net.minecraft.world.entity.ExperienceOrb;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 track A3, the cause of {@code EntityRemoveEvent}. Targets: the discards of the experience
 * orb. Runs only when the game discards; a no-op without plugins.
 */
@Mixin(value = ExperienceOrb.class, priority = ProtectionMixinPriority.VALUE)
abstract class ExperienceOrbRemoveCauseMixin {

    @WrapOperation(
            method = "tick()V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/ExperienceOrb;discard()V"),
            require = 1)
    private void eris$cause0(ExperienceOrb entity, Operation<Void> original) {
        Object[] outer = EntityLifeSupport.note(entity, EntityDiscard.Cause.DESPAWN);
        try {
            original.call(entity);
        } finally {
            EntityLifeSupport.endNote(outer);
        }
    }

    @WrapOperation(
            method = "merge(Lnet/minecraft/world/entity/ExperienceOrb;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/ExperienceOrb;discard()V"),
            require = 1)
    private void eris$cause1(ExperienceOrb entity, Operation<Void> original) {
        Object[] outer = EntityLifeSupport.note(entity, EntityDiscard.Cause.MERGE);
        try {
            original.call(entity);
        } finally {
            EntityLifeSupport.endNote(outer);
        }
    }

    @WrapOperation(
            method = "playerTouch(Lnet/minecraft/world/entity/player/Player;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/ExperienceOrb;discard()V"),
            require = 1)
    private void eris$cause2(ExperienceOrb entity, Operation<Void> original) {
        Object[] outer = EntityLifeSupport.note(entity, EntityDiscard.Cause.PICKUP);
        try {
            original.call(entity);
        } finally {
            EntityLifeSupport.endNote(outer);
        }
    }

    @WrapOperation(
            method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/ExperienceOrb;discard()V"),
            require = 1)
    private void eris$cause3(ExperienceOrb entity, Operation<Void> original) {
        Object[] outer = EntityLifeSupport.note(entity, EntityDiscard.Cause.DEATH);
        try {
            original.call(entity);
        } finally {
            EntityLifeSupport.endNote(outer);
        }
    }
}
