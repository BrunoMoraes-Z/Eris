// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.OrderProbe;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Test only (applied when {@code eris.test.mixinProbe} is set): another mod that answers {@code
 * NetworkRegistry#getCodec} at its "No registration" WARN, the shape of Forgified Fabric API, at
 * priority 2000 (ADR-037 amendment B). It serves ids whose path starts with {@code high}.
 */
@Mixin(value = NetworkRegistry.class, priority = 2000)
abstract class OrderProbePayloadCodecHighMixin {

    @Inject(
            method = "getCodec",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lorg/slf4j/Logger;warn(Ljava/lang/String;Ljava/lang/Object;)V",
                            ordinal = 0),
            cancellable = true,
            require = 1)
    private static void eris$probeHigh(
            ResourceLocation id,
            ConnectionProtocol protocol,
            PacketFlow flow,
            CallbackInfoReturnable<
                            StreamCodec<? super FriendlyByteBuf, ? extends CustomPacketPayload>>
                    cir) {
        var codec = OrderProbe.PAYLOAD_CODECS.get(id);
        if (codec != null && id.getPath().startsWith("high")) {
            cir.setReturnValue(codec);
        }
    }
}
