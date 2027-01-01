// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.PlayerMomentMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 B5: {@code PrePlayerAttackEntityEvent} and {@code PlayerAttackEntityCooldownResetEvent}.
 * Both come after NeoForge's {@code AttackEntityEvent} and the item's {@code onLeftClickEntity}: an
 * attack a mod cancels or takes over is not asked about.
 */
@Mixin(value = Player.class, priority = ProtectionMixinPriority.VALUE)
abstract class PlayerAttackAskMixin {

    // Whether the direct hit of the running attack landed; written only while a plugin listens.
    @Unique private boolean eris$landed;

    /**
     * Target: the {@code isAttackable} test of {@code Player#attack}. Reason: the event of an
     * attack the game will not make, which starts cancelled.
     */
    @ModifyExpressionValue(
            method = "attack(Lnet/minecraft/world/entity/Entity;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/Entity;isAttackable()Z"),
            require = 1)
    private boolean eris$notAttackable(boolean attackable, @Local(argsOnly = true) Entity target) {
        PlayerMomentMixinSupport.Handler hook = PlayerMomentMixinSupport.handler();
        if (!attackable && hook != null && PlayerMomentMixinSupport.real((Player) (Object) this)) {
            hook.refuseAttack((ServerPlayer) (Object) this, target, false);
        }
        return attackable;
    }

    /**
     * Target: the {@code skipAttackInteraction} call of {@code Player#attack}. Reason: the event,
     * asked after the one call the game makes (it has effects of its own, as on Paper). A refused
     * attack is skipped: no damage, no wear, no cooldown reset.
     */
    @WrapOperation(
            method = "attack(Lnet/minecraft/world/entity/Entity;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;skipAttackInteraction("
                                            + "Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$attack(Entity target, Entity attacker, Operation<Boolean> original) {
        boolean skip = original.call(target, attacker);
        PlayerMomentMixinSupport.Handler hook = PlayerMomentMixinSupport.handler();
        if (hook == null || !PlayerMomentMixinSupport.real((Player) (Object) this)) {
            return skip;
        }
        eris$landed = false;
        return hook.refuseAttack((ServerPlayer) (Object) this, target, !skip) || skip;
    }

    /**
     * Target: the {@code hurt} of the direct target in {@code Player#attack}. Reason: Paper raises
     * the cooldown event from the damage, so only for a hit that landed.
     */
    @ModifyExpressionValue(
            method = "attack(Lnet/minecraft/world/entity/Entity;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;hurt("
                                            + "Lnet/minecraft/world/damagesource/DamageSource;F)Z"),
            require = 1)
    private boolean eris$hit(boolean hurt) {
        if (hurt && PlayerMomentMixinSupport.handler() != null) {
            eris$landed = true;
        }
        return hurt;
    }

    /**
     * Target: the {@code resetAttackStrengthTicker} at the end of {@code Player#attack}, where
     * NeoForge moved it. Reason: {@code PlayerAttackEntityCooldownResetEvent}.
     */
    @WrapWithCondition(
            method = "attack(Lnet/minecraft/world/entity/Entity;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/player/Player;"
                                            + "resetAttackStrengthTicker()V"),
            require = 1)
    private boolean eris$cooldown(Player player, @Local(argsOnly = true) Entity target) {
        PlayerMomentMixinSupport.Handler hook = PlayerMomentMixinSupport.handler();
        if (hook == null || !eris$landed) {
            return true;
        }
        eris$landed = false;
        return !PlayerMomentMixinSupport.real(player)
                || !hook.refuseCooldownReset((ServerPlayer) player, target);
    }
}
