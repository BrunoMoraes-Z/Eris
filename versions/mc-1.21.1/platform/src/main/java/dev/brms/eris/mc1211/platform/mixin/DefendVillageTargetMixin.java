// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.brms.eris.bridge.EntityTarget;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.target.DefendVillageTargetGoal;
import net.minecraft.world.entity.animal.IronGolem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-052 target reason: a golem defending a village. */
@Mixin(value = DefendVillageTargetGoal.class, priority = ProtectionMixinPriority.VALUE)
abstract class DefendVillageTargetMixin {
    /** Target: {@code setTarget} in {@code start}. Reason: it defends the village. */
    @ModifyReceiver(
            method = "start()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/animal/IronGolem;setTarget(Lnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private IronGolem eris$village(IronGolem mob, LivingEntity target) {
        TargetMixinSupport.note(mob, target, EntityTarget.Reason.DEFEND_VILLAGE);
        return mob;
    }
}
