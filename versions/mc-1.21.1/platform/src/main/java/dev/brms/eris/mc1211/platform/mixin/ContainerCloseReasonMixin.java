// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.InventoryClose;
import dev.brms.eris.mc1211.platform.InventoryMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code ServerGamePacketListenerImpl#handleContainerClose}. Reason: {@code
 * InventoryCloseEvent#getReason} answers {@code PLAYER} (ADR-071 piece G4).
 */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = ProtectionMixinPriority.VALUE)
abstract class ContainerCloseReasonMixin {

    @WrapOperation(
            method = "handleContainerClose",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerPlayer;doCloseContainer()V"),
            require = 1)
    private void eris$client(ServerPlayer player, Operation<Void> original) {
        if (InventoryMixinSupport.closing() == null) {
            original.call(player);
        } else {
            InventoryMixinSupport.closeAs(
                    player, InventoryClose.Reason.PLAYER, () -> original.call(player));
        }
    }
}
