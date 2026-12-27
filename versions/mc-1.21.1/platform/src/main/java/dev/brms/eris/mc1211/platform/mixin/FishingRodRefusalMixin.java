// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code addFreshEntity} in {@code FishingRodItem#use}. Reason: the bobber's constructor
 * already made it the player's, so a refused one ({@code ProjectileLaunchEvent}) would leave the
 * player fishing with nothing, as Paper avoids.
 */
@Mixin(value = FishingRodItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class FishingRodRefusalMixin {

    @WrapOperation(
            method = "use",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$refused(
            Level level,
            Entity bobber,
            Operation<Boolean> original,
            @Local(argsOnly = true) Player player) {
        boolean added = original.call(level, bobber);
        if (!added && PluginSpawnRefusal.refused(bobber)) {
            player.fishing = null;
        }
        return added;
    }
}
