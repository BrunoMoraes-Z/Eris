// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.MobMovementMixinSupport;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.monster.ZombifiedPiglin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 E2: {@code PigZombieAngerEvent}. */
@Mixin(value = ZombifiedPiglin.class, priority = ProtectionMixinPriority.VALUE)
abstract class ZombifiedPiglinAngerMixin {

    /**
     * Target: the anger time write of {@code ZombifiedPiglin#startPersistentAngerTimer}. Reason: a
     * new anger. A refusal forgets the target and stops the retaliation, as Paper: otherwise the
     * game would ask again every tick and the group would be alerted.
     */
    @WrapOperation(
            method = "startPersistentAngerTimer",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/monster/ZombifiedPiglin;setRemainingPersistentAngerTime(I)V"),
            require = 1)
    private void eris$anger(ZombifiedPiglin self, int time, Operation<Void> original) {
        MobMovementMixinSupport.Handler handler = MobMovementMixinSupport.anger();
        if (handler == null) {
            original.call(self, time);
            return;
        }
        int answer = handler.anger(self, time);
        if (answer >= 0) {
            original.call(self, answer);
            return;
        }
        self.setPersistentAngerTarget(null);
        boolean stopped = false;
        for (WrappedGoal goal : self.targetSelector.getAvailableGoals()) {
            if (goal.getGoal() instanceof HurtByTargetGoal retaliation) {
                retaliation.stop();
                stopped = true;
            }
        }
        if (!stopped) {
            self.setTarget(null);
        }
    }
}
