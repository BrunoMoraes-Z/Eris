// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.WearMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 track I2: {@code PlayerRiptideEvent}, and a throw a damage handler made impossible. */
@Mixin(value = TridentItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class TridentItemWearMixin {

    /**
     * Target: the push of a riptide. Reason: the arguments are the velocity Paper reports. The
     * event cannot be cancelled; only a player a handler kicked is not pushed.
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
            return !WearMixinSupport.gone(player);
        }
        return true;
    }

    /**
     * Target: the thrown trident joining the level. Reason: a handler of its damage may have broken
     * or emptied it (an empty stack cannot be saved), moved it or kicked the thrower.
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
            @Local(argsOnly = true) LivingEntity thrower) {
        return WearMixinSupport.throwable(trident, thrower);
    }
}
