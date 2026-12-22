// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import dev.brms.eris.mc1211.platform.messaging.ErisRawPayload;
import dev.brms.eris.mc1211.platform.messaging.PluginChannels;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/**
 * Target: the codec of every custom payload, the anonymous class of {@code
 * CustomPacketPayload#codec} (same class and captured-field names in the development and the
 * production server jar). Reason (ADR-037 amendment B): a mod must win a channel however it
 * registers its codec, so Eris stays out of {@code NetworkRegistry#getCodec} and acts at both ends:
 *
 * <ul>
 *   <li>{@code encode}: a plugin message ({@link ErisRawPayload}) writes itself and no codec is
 *       looked up; every other payload takes the game's path. Not gated on {@code MESSAGING}: the
 *       type test is the early exit, and such a payload exists only if a plugin sent it, possibly
 *       while the bridge was closing.
 *   <li>{@code findCodec}: at the fallback to the discard codec, which is reached only when the
 *       vanilla map and {@code getCodec}, with every mod's injection, returned nothing.
 * </ul>
 *
 * With no plugins: one {@code instanceof} per custom payload written and one volatile read per
 * discarded message.
 */
@Mixin(
        targets = "net.minecraft.network.protocol.common.custom.CustomPacketPayload$1",
        priority = 1000)
abstract class CustomPayloadCodecMixin {

    @Shadow @Final ConnectionProtocol val$protocol;
    @Shadow @Final PacketFlow val$packetFlow;

    @WrapWithCondition(
            method =
                    "encode(Lnet/minecraft/network/FriendlyByteBuf;"
                            + "Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload$1;"
                                            + "writeCap(Lnet/minecraft/network/FriendlyByteBuf;"
                                            + "Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload$Type;"
                                            + "Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V"),
            require = 1)
    private boolean eris$writeOwn(
            @Coerce Object codec,
            FriendlyByteBuf buf,
            CustomPacketPayload.Type<?> type,
            CustomPacketPayload payload) {
        if (payload instanceof ErisRawPayload raw) {
            raw.write(buf);
            return false;
        }
        return true;
    }

    @ModifyExpressionValue(
            method = "findCodec",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload$FallbackProvider;"
                                            + "create(Lnet/minecraft/resources/ResourceLocation;)"
                                            + "Lnet/minecraft/network/codec/StreamCodec;"),
            require = 1)
    private StreamCodec<?, ?> eris$lastResort(
            StreamCodec<?, ?> discard, @Local(argsOnly = true) ResourceLocation id) {
        if (PlatformHooks.MESSAGING.active()) {
            return PluginChannels.codecFor(id, val$protocol, val$packetFlow, discard);
        }
        return discard;
    }
}
