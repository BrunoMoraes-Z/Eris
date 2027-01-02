// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.InventoryClose;
import dev.brms.eris.mc1211.platform.InventoryMixinSupport;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code stillValid} test of {@code Player#tick}. Reason: {@code
 * InventoryCloseEvent#getReason} answers {@code CANT_USE} (ADR-071 piece G4).
 */
@Mixin(value = Player.class, priority = ProtectionMixinPriority.VALUE)
abstract class PlayerCloseReasonMixin {

    @WrapOperation(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/player/Player;closeContainer()V"),
            require = 1)
    private void eris$unusable(Player player, Operation<Void> original) {
        if (InventoryMixinSupport.closing() == null) {
            original.call(player);
        } else {
            InventoryMixinSupport.closeAs(
                    player, InventoryClose.Reason.CANT_USE, () -> original.call(player));
        }
    }
}
