// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.MobMovementMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 E2: {@code EntityToggleGlideEvent}. The sites wrap the write of the gliding flag, so the
 * value is the one the game and every mod computed, NeoForge's {@code canElytraFly} included, and a
 * refusal skips the write: nothing is sent to the client and nothing is set that was not.
 */
@Mixin(value = LivingEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class LivingEntityGlideMixin {

    /**
     * Target: the flag write of {@code LivingEntity#updateFallFlying}, every tick. Reason: gliding
     * stops (landing, no elytra, a mod's elytra that gives up) or, for a mod, goes on.
     */
    @WrapWithCondition(
            method = "updateFallFlying",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/LivingEntity;setSharedFlag(IZ)V"),
            require = 1)
    private boolean eris$updated(LivingEntity self, int flag, boolean on) {
        MobMovementMixinSupport.Handler handler = MobMovementMixinSupport.glide();
        return handler == null
                || ((EntityAccess) self).eris$getSharedFlag(flag) == on
                || handler.glide(self, on);
    }

    /**
     * Target: the flag write of {@code LivingEntity#travel}. Reason: gliding ends on the ground.
     */
    @WrapWithCondition(
            method = "travel",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/LivingEntity;setSharedFlag(IZ)V"),
            require = 1)
    private boolean eris$landed(LivingEntity self, int flag, boolean on) {
        MobMovementMixinSupport.Handler handler = MobMovementMixinSupport.glide();
        return handler == null
                || ((EntityAccess) self).eris$getSharedFlag(flag) == on
                || handler.glide(self, on);
    }
}
