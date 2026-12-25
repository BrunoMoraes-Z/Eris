// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.EntityStateMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-050 combust: the one decision, and the notes of lava and lightning. */
@Mixin(value = Entity.class, priority = ProtectionMixinPriority.VALUE)
abstract class EntityCombustMixin {

    /**
     * Target: {@code igniteForTicks} in {@code Entity#igniteForSeconds}. Reason: every ignition of
     * the game and of mods passes here.
     */
    @WrapWithCondition(
            method = "igniteForSeconds(F)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/Entity;igniteForTicks(I)V"),
            require = 1)
    private boolean eris$combust(Entity self, int ticks, @Local(argsOnly = true) float seconds) {
        EntityStateMixinSupport.Combust handler = EntityStateMixinSupport.combust();
        return handler == null || handler.allows(self, seconds);
    }

    /**
     * Target: {@code igniteForSeconds} in {@code Entity#lavaHurt}. Reason: notes lava; only a
     * living entity that is not burning yet fires an event, as on Paper.
     */
    @ModifyReceiver(
            method = "lavaHurt()V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/Entity;igniteForSeconds(F)V"),
            require = 1)
    private Entity eris$lava(Entity victim, float seconds) {
        if (EntityStateMixinSupport.combust() != null) {
            boolean event = victim instanceof LivingEntity && victim.getRemainingFireTicks() <= 0;
            EntityStateMixinSupport.note(
                    victim,
                    event ? EntityStateMixinSupport.Fire.LAVA : EntityStateMixinSupport.Fire.SILENT,
                    null,
                    null);
        }
        return victim;
    }

    /**
     * Target: {@code igniteForSeconds} in {@code Entity#thunderHit}. Reason: notes the bolt as the
     * combuster.
     */
    @ModifyReceiver(
            method =
                    "thunderHit(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LightningBolt;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/Entity;igniteForSeconds(F)V"),
            require = 1)
    private Entity eris$lightning(
            Entity victim, float seconds, @Local(argsOnly = true) LightningBolt bolt) {
        if (EntityStateMixinSupport.combust() != null) {
            EntityStateMixinSupport.note(
                    victim,
                    bolt.getCause() instanceof FakePlayer
                            ? EntityStateMixinSupport.Fire.SILENT
                            : EntityStateMixinSupport.Fire.LIGHTNING,
                    null,
                    bolt);
        }
        return victim;
    }
}
