// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.ConfigSendQueue;
import dev.brms.eris.mc1211.platform.ConfigSendQueueHolder;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code ServerConfigurationPacketListenerImpl#isAcceptingMessages}. Reason: ADR-018
 * Amendment E.2 item 4. A kick from the network thread closes the channel at once in NeoForge, and
 * NeoForge relies on it (inbound packets, server-thread handlers and the next configuration task
 * are all gated by this method). While Eris holds that kick in the send queue the listener reports
 * closed, so the same code stops. With no queue (no plugin ever armed this listener) the value is
 * unchanged, at the cost of one field read.
 */
@Mixin(value = ServerConfigurationPacketListenerImpl.class, priority = 1000)
abstract class ConfigDisconnectPendingMixin {

    @ModifyReturnValue(method = "isAcceptingMessages()Z", at = @At("RETURN"), require = 1)
    private boolean eris$closedWhileKickQueued(boolean accepting) {
        // Null when ConfigSendOrderMixin is left out of a run (test property).
        if ((Object) this instanceof ConfigSendQueueHolder holder) {
            ConfigSendQueue queue = holder.eris$sendQueue();
            if (queue != null && queue.disconnectPending()) {
                return false;
            }
        }
        return accepting;
    }
}
