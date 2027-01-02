// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.WearMixinSupport;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 track I2: {@code PlayerShieldDisableEvent}. Asked where the attacker is known; a {@code
 * disableShield()} anybody else calls has none and is not asked about, as on Paper.
 */
@Mixin(value = Player.class, priority = ProtectionMixinPriority.VALUE)
abstract class ShieldDisableMixin {

    /**
     * Target: the {@code disableShield} call of a blocked hit. Reason: a refusal keeps the whole of
     * it from happening (cooldown, lowered shield and sound).
     */
    @WrapOperation(
            method = "blockUsingShield",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/player/Player;disableShield()V"),
            require = 1)
    private void eris$disable(
            Player player,
            Operation<Void> original,
            @Local(argsOnly = true) LivingEntity attacker) {
        WearMixinSupport.Shield handler = WearMixinSupport.shield();
        if (handler == null) {
            original.call(player);
            return;
        }
        int ticks = handler.ticks(player, attacker);
        if (ticks == WearMixinSupport.REFUSED || WearMixinSupport.gone(player)) {
            return;
        }
        int previous = WearMixinSupport.shieldTicks(ticks);
        try {
            original.call(player);
        } finally {
            WearMixinSupport.shieldTicks(previous);
        }
    }

    /** Target: the duration in {@code disableShield}. Reason: the ticks a plugin gave. */
    @ModifyExpressionValue(
            method = "disableShield",
            at = @At(value = "CONSTANT", args = "intValue=100"),
            require = 1)
    private int eris$ticks(int ticks) {
        int noted = WearMixinSupport.shieldTicks();
        if (noted == WearMixinSupport.NOT_ASKED) {
            return ticks;
        }
        // Only the game's own cooldown takes it, not one a handler of that cooldown starts.
        WearMixinSupport.shieldTicks(WearMixinSupport.NOT_ASKED);
        return noted;
    }
}
