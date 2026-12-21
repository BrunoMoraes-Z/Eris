// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.InventoryMixinSupport;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: the head of {@code ServerGamePacketListenerImpl#handleSetCreativeModeSlot}. Reason: a
 * creative-mode client writes slots without any container click, so neither the click Mixin nor a
 * NeoForge event sees it, and Bukkit's {@code InventoryCreativeEvent} must be able to veto it. The
 * packet handler first runs on the network thread and is re-queued, so the injection acts only on
 * the server thread and only for a creative player. A cancelled write resends the player's screen.
 */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = 1)
abstract class ServerGamePacketListenerImplCreativeMixin {

    @Shadow public ServerPlayer player;

    @Inject(method = "handleSetCreativeModeSlot", at = @At("HEAD"), cancellable = true, require = 1)
    private void eris$creative(ServerboundSetCreativeModeSlotPacket packet, CallbackInfo ci) {
        // A tiny shell: the slow path must not receive the CallbackInfo (it would escape on every
        // call while a handler is installed); it answers whether to cancel.
        if (InventoryMixinSupport.handler() == null) {
            return;
        }
        if (eris$creativeSlow(packet)) {
            ci.cancel();
        }
    }

    /** Returns true when the write must be cancelled. */
    private boolean eris$creativeSlow(ServerboundSetCreativeModeSlotPacket packet) {
        InventoryMixinSupport.Handler handler = InventoryMixinSupport.handler();
        if (handler == null || !player.server.isSameThread() || !player.gameMode.isCreative()) {
            return false;
        }
        if (handler.creative(player, packet.slotNum(), packet.itemStack())) {
            player.inventoryMenu.sendAllDataToRemote();
            return true;
        }
        return false;
    }
}
