// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import dev.brms.eris.mc1211.platform.messaging.PluginChannels;
import java.util.Set;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Plugin messaging (ADR-037) on NeoForge's payload registry. Targets and reasons:
 *
 * <ul>
 *   <li>the "No registration" WARN of {@code getCodec}: it is skipped for an id plugins use, which
 *       the lookup asks about on every message. Cosmetic, so {@code require = 0}: it must not stop
 *       a boot. A mod's injection at the same call still runs first (a late injector). Without
 *       plugins the log equals stock NeoForge.
 *   <li>{@code register} (tail): records the id of every payload a mod registers, a cheap first
 *       answer to "does a mod own this id".
 *   <li>{@code onMinecraftRegister} and {@code onMinecraftUnregister} (the {@code addAll} and
 *       {@code removeAll} results on NeoForge's ad-hoc channel set): the client's channel list
 *       changed.
 * </ul>
 *
 * With no plugins {@link PlatformHooks#MESSAGING} is off and the WARN and registration hooks return
 * on that read; {@code register} runs once per payload at startup.
 */
@Mixin(value = NetworkRegistry.class, priority = 1000)
abstract class NetworkRegistryMixin {

    @WrapWithCondition(
            method = "getCodec",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lorg/slf4j/Logger;warn(Ljava/lang/String;Ljava/lang/Object;)V",
                            ordinal = 0),
            require = 0)
    private static boolean eris$noRegistrationWarn(Logger logger, String message, Object id) {
        return !(PlatformHooks.MESSAGING.active()
                && id instanceof ResourceLocation channel
                && PluginChannels.claimed(channel));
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
