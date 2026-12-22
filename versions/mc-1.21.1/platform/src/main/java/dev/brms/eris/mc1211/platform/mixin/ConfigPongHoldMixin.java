// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.ConfigPongHold;
import dev.brms.eris.mc1211.platform.NegotiationGuardState;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Target: {@code ServerConfigurationPacketListenerImpl#handlePong(ServerboundPongPacket)}. Reason:
 * ADR-018 Amendment D (gap G3, inbound half). NeoForge answers the pong of id 0 with {@code
 * initializeOtherConnection} and {@code runConfiguration}, which read what the client's earlier
 * {@code CUSTOM_PAYLOAD} packets set; ProtocolLib re-injects the observed ones a tick later, so the
 * pong overtakes them. With a plugin holding the NMS grant the pong is released behind the plugins'
 * inbound hops ({@link ConfigPongHold}); the whole handler is wrapped (not only {@code
 * runConfiguration}) because the hold must cover {@code initializeOtherConnection} too.
 *
 * <p>A tiny shell: with no grant, or for a pong that is not id 0, the original is called at once.
 */
@Mixin(value = ServerConfigurationPacketListenerImpl.class, priority = 1000)
abstract class ConfigPongHoldMixin {

    @WrapMethod(
            method = "handlePong(Lnet/minecraft/network/protocol/common/ServerboundPongPacket;)V",
            require = 1)
    private void eris$holdPong(ServerboundPongPacket packet, Operation<Void> original) {
        if (!NegotiationGuardState.grantedPluginEnabled() || packet.getId() != 0) {
            original.call(packet);
            return;
        }
        ConfigPongHold.hold(
                (ServerConfigurationPacketListenerImpl) (Object) this, packet, original);
    }
}
