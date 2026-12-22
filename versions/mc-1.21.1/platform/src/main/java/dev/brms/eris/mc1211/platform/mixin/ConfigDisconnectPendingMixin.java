// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.ConfigSendQueue;
import dev.brms.eris.mc1211.platform.ConfigSendQueueHolder;
import dev.brms.eris.mc1211.platform.ConfigTaskResume;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code ServerConfigurationPacketListenerImpl#isAcceptingMessages} and the call of it in
 * {@code #startNextTask}. Reason: ADR-018 Amendments E.2 item 4 and E.12. A kick from the network
 * thread closes the channel at once in NeoForge, and NeoForge relies on it (inbound packets,
 * server-thread handlers and the next configuration task are all gated by this method). While Eris
 * holds that kick in the send queue the listener reports closed, so the same code stops. Another
 * mod can cancel the kick: the task start that was skipped meanwhile is then made up. With no queue
 * (no plugin ever armed this listener) both values are unchanged, at the cost of one field read.
 */
@Mixin(value = ServerConfigurationPacketListenerImpl.class, priority = 1000)
abstract class ConfigDisconnectPendingMixin implements ConfigTaskResume {

    @Shadow private ConfigurationTask currentTask;

    @Shadow
    private void startNextTask() {
        throw new AssertionError();
    }

    @Unique
    private ConfigSendQueue eris$queueOfThisListener() {
        // Not a holder when ConfigSendOrderMixin is left out of a run (test property).
        return (Object) this instanceof ConfigSendQueueHolder holder
                ? holder.eris$sendQueue()
                : null;
    }

    @ModifyReturnValue(method = "isAcceptingMessages()Z", at = @At("RETURN"), require = 1)
    private boolean eris$closedWhileKickQueued(boolean accepting) {
        ConfigSendQueue queue = eris$queueOfThisListener();
        return queue != null && queue.disconnectPending() ? false : accepting;
    }

    /** Records the skip under the queue's lock, so a cancel cannot fall between the two. */
    @ModifyExpressionValue(
            method = "startNextTask()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/network/ServerConfigurationPacketListenerImpl;isAcceptingMessages()Z"),
            require = 1)
    private boolean eris$recordSkippedStart(boolean accepting) {
        ConfigSendQueue queue = eris$queueOfThisListener();
        if (queue == null) {
            return accepting;
        }
        // Read again after the queue's answer: a cancel may have landed since the call.
        return !queue.skipTaskStart()
                && ((ServerConfigurationPacketListenerImpl) (Object) this)
                        .getConnection()
                        .isConnected();
    }

    @Override
    public void eris$resumeTaskStart() {
        if (currentTask != null) {
            return;
        }
        try {
            startNextTask();
        } catch (Throwable t) {
            // As if a handler had thrown in the pipeline.
            ((ServerConfigurationPacketListenerImpl) (Object) this)
                    .getConnection()
                    .channel()
                    .pipeline()
                    .fireExceptionCaught(t);
        }
    }
}
