// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.OrderProbe;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Test only: see {@link OrderProbeMenuMixin}; for the hotbar selection. */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = 1000)
abstract class OrderProbeHeldMixin {

    @Inject(method = "handleSetCarriedItem", at = @At("HEAD"), cancellable = true, require = 1)
    private void probe$held(ServerboundSetCarriedItemPacket packet, CallbackInfo ci) {
        OrderProbe.HELD.incrementAndGet();
    }
}
