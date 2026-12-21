// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.InventoryMixinSupport;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: the head of {@code ServerGamePacketListenerImpl#handleSetCarriedItem}. Reason: NeoForge
 * has no event for the player choosing another hotbar slot, and Bukkit's {@code
 * PlayerItemHeldEvent} must be able to veto it. The packet handler first runs on the network thread
 * and is re-queued to the server thread, so the injection acts only on the server thread and only
 * for a valid slot. A cancelled change resends the old selection.
 */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = 1)
abstract class ServerGamePacketListenerImplHeldSlotMixin {

    @Shadow public ServerPlayer player;

    @Inject(method = "handleSetCarriedItem", at = @At("HEAD"), cancellable = true, require = 1)
    private void eris$held(ServerboundSetCarriedItemPacket packet, CallbackInfo ci) {
        // A tiny shell: the slow path must not receive the CallbackInfo (it would escape on every
        // call while a handler is installed); it answers whether to cancel.
        if (InventoryMixinSupport.handler() == null) {
            return;
        }
        if (eris$heldSlow(packet)) {
            ci.cancel();
        }
    }

    /** Returns true when the selection must be cancelled. */
    private boolean eris$heldSlow(ServerboundSetCarriedItemPacket packet) {
        InventoryMixinSupport.Handler handler = InventoryMixinSupport.handler();
        if (handler == null || !player.server.isSameThread()) {
            return false;
        }
        int next = packet.getSlot();
        if (next < 0 || next > 8 || next == player.getInventory().selected) {
            return false;
        }
        int previous = player.getInventory().selected;
        if (handler.held(player, next)) {
            player.connection.send(new ClientboundSetCarriedItemPacket(previous));
            return true;
        }
        return false;
    }
}
