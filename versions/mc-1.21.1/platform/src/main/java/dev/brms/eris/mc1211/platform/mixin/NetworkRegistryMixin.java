// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import dev.brms.eris.mc1211.platform.messaging.PluginChannels;
import java.util.Set;
import net.minecraft.network.Connection;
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
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Plugin messaging (ADR-037) on NeoForge's payload registry. Targets and reasons:
 *
 * <ul>
 *   <li>{@code getCodec}: NeoForge decodes an unregistered channel into a {@code DiscardedPayload}
 *       that keeps no bytes. For a channel plugins listen on or send on, and that NeoForge has no
 *       registration for, the wrapper returns the raw codec of {@code ErisRawPayload}. Anything
 *       else, including every mod and vanilla channel, goes to the original untouched. The original
 *       is not called first for a served channel: it would log NeoForge's "No registration" WARN on
 *       every message; {@code PluginChannels#reserved} already knows whether NeoForge has a
 *       registration.
 *   <li>{@code register} (tail): records the id of every payload a mod registers, so a plugin can
 *       never shadow a mod channel.
 *   <li>{@code onMinecraftRegister} and {@code onMinecraftUnregister} (the {@code addAll} and
 *       {@code removeAll} results on NeoForge's ad-hoc channel set): the client's channel list
 *       changed; the platform keeps its own immutable copy per connection and fires the
 *       channel-change hook after NeoForge's own change.
 * </ul>
 *
 * With no plugins {@link PlatformHooks#MESSAGING} is off and the wrapper and the two registration
 * hooks return on that read; {@code register} runs once per payload at startup.
 */
@Mixin(value = NetworkRegistry.class, priority = 1000)
abstract class NetworkRegistryMixin {

    @WrapMethod(method = "getCodec", require = 1)
    private static StreamCodec<? super FriendlyByteBuf, ? extends CustomPacketPayload> eris$codec(
            ResourceLocation id,
            ConnectionProtocol protocol,
            PacketFlow flow,
            Operation<StreamCodec<? super FriendlyByteBuf, ? extends CustomPacketPayload>>
                    original) {
        if (PlatformHooks.MESSAGING.active()) {
            StreamCodec<? super FriendlyByteBuf, ? extends CustomPacketPayload> raw =
                    PluginChannels.codecFor(id, protocol, flow);
            if (raw != null) {
                return raw;
            }
        }
        return original.call(id, protocol, flow);
    }

    @Inject(
            method =
                    "register(Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload$Type;"
                            + "Lnet/minecraft/network/codec/StreamCodec;"
                            + "Lnet/neoforged/neoforge/network/handling/IPayloadHandler;"
                            + "Ljava/util/List;Ljava/util/Optional;Ljava/lang/String;Z)V",
            at = @At("TAIL"),
            require = 1)
    private static void eris$modRegistered(
            CustomPacketPayload.Type<?> type,
            StreamCodec<?, ?> codec,
            net.neoforged.neoforge.network.handling.IPayloadHandler<?> handler,
            java.util.List<ConnectionProtocol> protocols,
            java.util.Optional<PacketFlow> flow,
            String version,
            boolean optional,
            CallbackInfo ci) {
        PluginChannels.modRegistered(type.id());
    }

    // Read at the call that changes NeoForge's own ad-hoc set, so a registration NeoForge refused
    // (too many channels) is not tracked; a value hook rather than a wrap or a tail inject, which
    // allocate on a path every plugin-free server runs (measured, NoPluginAllocationGameTests).
    @ModifyExpressionValue(
            method = "onMinecraftRegister",
            at = @At(value = "INVOKE", target = "Ljava/util/Set;addAll(Ljava/util/Collection;)Z"),
            require = 1)
    private static boolean eris$clientRegistered(
            boolean changed,
            @Local(argsOnly = true) Connection connection,
            @Local(argsOnly = true) Set<ResourceLocation> channels) {
        if (PlatformHooks.MESSAGING.active()) {
            PluginChannels.clientRegistered(connection, channels, true);
        }
        return changed;
    }

    @ModifyExpressionValue(
            method = "onMinecraftUnregister",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Ljava/util/Set;removeAll(Ljava/util/Collection;)Z"),
            require = 1)
    private static boolean eris$clientUnregistered(
            boolean changed,
            @Local(argsOnly = true) Connection connection,
            @Local(argsOnly = true) Set<ResourceLocation> channels) {
        if (PlatformHooks.MESSAGING.active()) {
            PluginChannels.clientRegistered(connection, channels, false);
        }
        return changed;
    }
}
