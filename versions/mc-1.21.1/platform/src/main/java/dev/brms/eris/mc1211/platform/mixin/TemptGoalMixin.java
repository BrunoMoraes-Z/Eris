// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.TemptGoal;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-052 temptation of goal mobs (reason {@code TEMPT}). */
@Mixin(value = TemptGoal.class, priority = ProtectionMixinPriority.VALUE)
abstract class TemptGoalMixin {

    @Shadow @Final protected PathfinderMob mob;

    /** Target: the player search in {@code TemptGoal#canUse}. Reason: a plugin may refuse it. */
    @ModifyExpressionValue(
            method = "canUse()Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;getNearestPlayer(Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/world/entity/player/Player;"),
            require = 1)
    private Player eris$tempt(Player found) {
        TargetMixinSupport.Handler handler = TargetMixinSupport.handler();
        return handler == null || found == null ? found : handler.tempted(mob, found);
    }
}
