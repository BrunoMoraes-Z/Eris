// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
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

    // One bit per running attack, the innermost lowest: whether its direct hit landed. A stack, so
    // that an attack made inside another one leaves the outer's. Written only while a plugin
    // listens; bits an attack leaves behind (a deflected projectile) lie below and are not read.
    @Unique private long eris$hits;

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
    @ModifyExpressionValue(
            method = "attack(Lnet/minecraft/world/entity/Entity;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;skipAttackInteraction("
                                            + "Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$askAttack(boolean skip, @Local(argsOnly = true) Entity target) {
        PlayerMomentMixinSupport.Handler hook = PlayerMomentMixinSupport.handler();
        if (hook == null || !PlayerMomentMixinSupport.real((Player) (Object) this)) {
            return skip;
        }
        boolean refused =
                hook.refuseAttack((ServerPlayer) (Object) this, target, !skip) || skip;
        if (!refused) {
            eris$hits <<= 1;
        }
        return refused;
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
    private boolean eris$landedHit(boolean hurt) {
        if (hurt && PlayerMomentMixinSupport.handler() != null) {
            eris$hits |= 1L;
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
    private boolean eris$askCooldown(Player player, @Local(argsOnly = true) Entity target) {
        PlayerMomentMixinSupport.Handler hook = PlayerMomentMixinSupport.handler();
        boolean landed = (eris$hits & 1L) != 0;
        eris$hits >>>= 1;
        if (hook == null || !landed) {
            return true;
        }
        return !PlayerMomentMixinSupport.real(player)
                || !hook.refuseCooldownReset((ServerPlayer) player, target);
    }
}
