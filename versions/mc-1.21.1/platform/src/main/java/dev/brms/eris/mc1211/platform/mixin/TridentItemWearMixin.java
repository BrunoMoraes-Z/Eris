// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.WearMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 track I2: {@code PlayerRiptideEvent}, and a throw that a plugin's damage broke. */
@Mixin(value = TridentItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class TridentItemWearMixin {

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
     * Target: the thrown trident joining the level. Reason: the game never breaks a trident by
     * throwing it, a plugin's damage can: the emptied stack would fly and then fail to save.
     */
    @WrapWithCondition(
            method = "releaseUsing",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$broken(
            Level level, Entity thrown, @Local(argsOnly = true) ItemStack trident) {
        return !WearMixinSupport.brokeByEdit(trident);
    }
}
