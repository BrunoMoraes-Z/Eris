// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.compat;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.ModBreakSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code BackpackBlock#hasPermissionsToPickup} of Sophisticated Backpacks. Reason
 * (ADR-067): a sneak click picks a placed backpack up, contents included, on {@code
 * RightClickBlock} before plugins are asked about the click, without a {@code BreakEvent}.
 */
@Pseudo
@Mixin(
        targets = "net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackBlock",
        priority = ProtectionPriority.VALUE,
        remap = false)
abstract class BackpackPickupMixin {

    @ModifyReturnValue(
            method =
                    "hasPermissionsToPickup(Lnet/minecraft/world/entity/player/Player;"
                            + "Lnet/minecraft/core/BlockPos;)Z",
            at = @At("RETURN"),
            require = 0)
    private static boolean eris$modbreak(boolean allowed, Player player, BlockPos pos) {
        return allowed && !ModBreakSupport.refused(player.level(), pos, player);
    }
}
