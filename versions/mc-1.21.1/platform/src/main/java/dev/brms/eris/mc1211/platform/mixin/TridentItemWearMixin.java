// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import dev.brms.eris.mc1211.platform.WearMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** ADR-071 track I2: {@code PlayerRiptideEvent}, and a throw a damage handler made impossible. */
@Mixin(value = TridentItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class TridentItemWearMixin {

    private static final int ASKED = 1;
    private static final int ASKED_HELD = 2;

    /**
     * Target: the push of a riptide. Reason: the arguments are the velocity Paper reports. Always
     * answers true, the event cannot be cancelled.
     */
    @WrapWithCondition(
            method = "releaseUsing",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/player/Player;push(DDD)V"),
            require = 1)
    private boolean eris$riptide(
            Player player,
            double x,
            double y,
            double z,
            @Local(argsOnly = true) ItemStack trident) {
        WearMixinSupport.Riptide handler = WearMixinSupport.riptide();
        if (handler != null) {
            handler.launched(player, trident, x, y, z);
        }
        return true;
    }

    /**
     * Target: the start of the release. Reason: whether a plugin will be asked about the damage (a
     * handler may unregister itself), and whether the trident lies in the inventory before that.
     */
    @Inject(method = "releaseUsing", at = @At("HEAD"), require = 1)
    private void eris$held(
            ItemStack trident,
            Level level,
            LivingEntity thrower,
            int timeLeft,
            CallbackInfo ci,
            @Share("eris$asked") LocalIntRef asked) {
        if (WearMixinSupport.damage() != null) {
            asked.set(
                    thrower instanceof Player player && WearMixinSupport.holds(player, trident)
                            ? ASKED_HELD
                            : ASKED);
        }
    }

    /**
     * Target: the thrown trident joining the level. Reason: a handler of its damage may have broken
     * or emptied it (an empty stack cannot be saved) or moved it.
     */
    @WrapWithCondition(
            method = "releaseUsing",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$throwable(
            Level level,
            Entity thrown,
            @Local(argsOnly = true) ItemStack trident,
            @Local(argsOnly = true) LivingEntity thrower,
            @Share("eris$asked") LocalIntRef asked) {
        return asked.get() == 0
                || WearMixinSupport.throwable(trident, thrower, asked.get() == ASKED_HELD);
    }
}
