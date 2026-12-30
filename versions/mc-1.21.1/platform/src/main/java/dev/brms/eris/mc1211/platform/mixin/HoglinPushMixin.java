// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.BlastMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.hoglin.HoglinBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 B3: a hoglin's throw. */
@Mixin(value = HoglinBase.class, priority = ProtectionMixinPriority.VALUE)
interface HoglinPushMixin {

    /**
     * Target: the {@code push} of {@code HoglinBase#throwTarget}. Reason (ADR-071 B3): {@code
     * EntityPushedByEntityAttackEvent}; a condition, so nothing is boxed.
     */
    @WrapWithCondition(
            method = "throwTarget",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/LivingEntity;push(DDD)V"),
            require = 1)
    private static boolean eris$throw(
            LivingEntity target,
            double x,
            double y,
            double z,
            @Local(argsOnly = true, ordinal = 0) LivingEntity hoglin) {
        BlastMixinSupport.Push handler = BlastMixinSupport.push();
        return handler == null || BlastMixinSupport.attackPush(handler, target, hoglin, x, y, z);
    }
}
