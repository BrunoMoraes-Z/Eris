// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.MobMovementMixinSupport;
import java.util.List;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 E2: the goal that looks for a player who stares, where {@code EndermanAttackPlayerEvent}
 * is asked during a search and {@code EndermanEscapeEvent} of a stare from close by.
 */
@Mixin(
        targets = "net.minecraft.world.entity.monster.EnderMan$EndermanLookForPlayerGoal",
        priority = ProtectionMixinPriority.VALUE)
abstract class EndermanStareGoalMixin {

    /**
     * Target: the player search of {@code canUse}. Reason: the game walks the live player list and
     * asks about each player inside the walk. A handler that sends a player away would change the
     * list under it, which stops the server, so with a listener the search walks a copy.
     */
    @WrapOperation(
            method = "canUse",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;getNearestPlayer(Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/world/entity/player/Player;"),
            require = 1)
    private Player eris$search(
            Level level,
            TargetingConditions conditions,
            LivingEntity seeker,
            Operation<Player> original) {
        if (MobMovementMixinSupport.stare() == null) {
            return original.call(level, conditions, seeker);
        }
        Player found =
                level.getNearestEntity(
                        List.copyOf(level.players()),
                        conditions,
                        seeker,
                        seeker.getX(),
                        seeker.getY(),
                        seeker.getZ());
        // A handler may have taken the one it was asked about out of the level.
        return found != null && !found.isRemoved() && found.level() == level ? found : null;
    }

    /** Target: the {@code teleport} call of the goal's tick. */
    @WrapOperation(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/monster/EnderMan;teleport()Z"),
            require = 1)
    private boolean eris$escape(EnderMan self, Operation<Boolean> original) {
        MobMovementMixinSupport.Handler handler = MobMovementMixinSupport.escape();
        if (handler != null && !handler.escape(self, MobMovementMixinSupport.Escape.STARE)) {
            return false;
        }
        return original.call(self);
    }
}
