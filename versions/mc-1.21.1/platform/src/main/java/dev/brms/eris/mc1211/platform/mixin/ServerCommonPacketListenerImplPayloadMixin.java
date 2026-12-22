// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import dev.brms.eris.mc1211.platform.messaging.ErisRawPayload;
import dev.brms.eris.mc1211.platform.messaging.PluginChannels;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.BrandPayload;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code NetworkRegistry.isModdedPayload} call in {@code
 * ServerCommonPacketListenerImpl#handleCustomPayload}, the branch that treats a payload with an
 * unknown channel as a modded one and disconnects the player (the game listener and the
 * configuration listener both call this method through {@code super}). Reason (ADR-037): a plugin
 * message arrives as an {@code ErisRawPayload}; it must reach the plugins and must not reach that
 * branch. The handler answers "not modded" for such a payload after queuing its delivery to the
 * server thread, and passes every other value through. It runs on the network thread, as the method
 * does on NeoForge.
 *
 * <p>The same call sees the client's {@code minecraft:brand}, which plugins may listen for (ADR-037
 * amendment B.5): it is only observed, the game gets the value it computed.
 *
 * <p>Without plugins: one volatile read and, for the rare modded payload, one type test.
 */
@Mixin(value = ServerCommonPacketListenerImpl.class, priority = 1000)
abstract class ServerCommonPacketListenerImplPayloadMixin {

    @ModifyExpressionValue(
            method = "handleCustomPayload",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/network/registration/NetworkRegistry;isModdedPayload(Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)Z"),
            require = 1)
    private boolean eris$rawPayload(
            boolean modded, @Local(argsOnly = true) ServerboundCustomPayloadPacket packet) {
        if (PlatformHooks.MESSAGING.active() && packet.payload() instanceof BrandPayload brand) {
            PluginChannels.brand((ServerCommonPacketListenerImpl) (Object) this, brand.brand());
        }
        if (modded && packet.payload() instanceof ErisRawPayload raw) {
            if ((Object) this instanceof ServerGamePacketListenerImpl game) {
                PluginChannels.inbound(game, raw);
            }
            return false;
        }
        return modded;
    }
}
