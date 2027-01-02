// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import dev.brms.eris.mc1211.platform.MobMovementMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

/** ADR-071 E2: {@code EndermanAttackPlayerEvent} and {@code EndermanEscapeEvent}. */
@Mixin(value = EnderMan.class, priority = ProtectionMixinPriority.VALUE)
abstract class EnderManBehaviourMixin {

    // The refusal of the runaway in hand, from its first write to its teleport.
    @Unique private boolean eris$stays;

    /**
     * Target: the last return of {@code EnderMan#isLookingAtMe}, the look itself. The earlier return
     * is a mod's or a mask's refusal, after which nothing is asked.
     */
    @ModifyReturnValue(method = "isLookingAtMe", at = @At("TAIL"), require = 1)
    private boolean eris$stare(boolean looking, Player player) {
        MobMovementMixinSupport.Handler handler = MobMovementMixinSupport.stare();
        return handler == null ? looking : handler.stare((EnderMan) (Object) this, player, looking);
    }

    /**
     * Target: the target reset of the daylight escape in {@code customServerAiStep}. Reason: one
     * question before the target is forgotten and the enderman teleports.
     */
    @WrapWithCondition(
            method = "customServerAiStep",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/monster/EnderMan;setTarget(Lnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private boolean eris$runaway(EnderMan self, LivingEntity target) {
        MobMovementMixinSupport.Handler handler = MobMovementMixinSupport.escape();
        eris$stays =
                handler != null && !handler.escape(self, MobMovementMixinSupport.Escape.RUNAWAY);
        return !eris$stays;
    }

    /** Target: the teleport of the daylight escape. */
    @WrapOperation(
            method = "customServerAiStep",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/monster/EnderMan;teleport()Z"),
            require = 1)
    private boolean eris$runawayTeleport(EnderMan self, Operation<Boolean> original) {
        boolean stays = eris$stays;
        eris$stays = false;
        return !stays && original.call(self);
    }

    /**
     * Target: the teleport tries of {@code hurt} for a projectile or a potion, after the water
     * check. Reason: one question for all tries; a refusal leaves the damage answer as it is.
     */
    @WrapOperation(
            method = "hurt",
            slice =
                    @Slice(
                            from =
                                    @At(
                                            value = "INVOKE",
                                            target =
                                                    "Lnet/minecraft/world/entity/monster/EnderMan;hurtWithCleanWater(Lnet/minecraft/world/damagesource/DamageSource;Lnet/minecraft/world/entity/projectile/ThrownPotion;F)Z")),
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/monster/EnderMan;teleport()Z"),
            require = 1)
    private boolean eris$dodge(
            EnderMan self,
            Operation<Boolean> original,
            @Share("dodge") LocalIntRef answer) {
        MobMovementMixinSupport.Handler handler = MobMovementMixinSupport.escape();
        // 0 not asked, 1 allowed, 2 refused.
        if (handler != null && answer.get() == 0 && !self.level().isClientSide) {
            answer.set(handler.escape(self, MobMovementMixinSupport.Escape.INDIRECT) ? 1 : 2);
        }
        return answer.get() != 2 && original.call(self);
    }
}
