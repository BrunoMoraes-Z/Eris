// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.BreakDoorGoal;
import net.minecraft.world.entity.ai.goal.DoorInteractGoal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-045: a mob finishes breaking a door ({@code EntityBreakDoorEvent}). */
@Mixin(value = BreakDoorGoal.class, priority = ProtectionMixinPriority.VALUE)
abstract class BreakDoorGoalMixin extends DoorInteractGoal {

    private BreakDoorGoalMixin(Mob mob) {
        super(mob);
    }

    /**
     * Target: the {@code isValidDifficulty} call of {@code BreakDoorGoal#tick}, which the game
     * makes only in the tick the door would break. Reason: a refusal keeps the door, and the goal
     * ends and starts again from zero.
     */
    @ModifyExpressionValue(
            method = "tick()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/ai/goal/BreakDoorGoal;isValidDifficulty(Lnet/minecraft/world/Difficulty;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$breakDoor(boolean valid) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.change();
        if (handler == null || !valid) {
            return valid;
        }
        return !EntityWorldMixinSupport.doorRefused(handler, mob.level(), mob, doorPos);
    }
}
