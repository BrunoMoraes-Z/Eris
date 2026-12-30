// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.BlastMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.warden.SonicBoom;
import net.minecraft.world.entity.monster.warden.Warden;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 B3: the warden's sonic boom. */
@Mixin(value = SonicBoom.class, priority = ProtectionMixinPriority.VALUE)
abstract class SonicBoomPushMixin {

    /**
     * Target: the {@code push} of the lambda of {@code SonicBoom#tick}. Reason (ADR-071 B3): {@code
     * EntityPushedByEntityAttackEvent}; a condition, so nothing is boxed.
     */
    @WrapWithCondition(
            method = "lambda$tick$2",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/LivingEntity;push(DDD)V"),
            require = 1)
    private static boolean eris$boom(
            LivingEntity target,
            double x,
            double y,
            double z,
            @Local(argsOnly = true) Warden warden) {
        BlastMixinSupport.Push handler = BlastMixinSupport.push();
        return handler == null || BlastMixinSupport.attackPush(handler, target, warden, x, y, z);
    }
}
