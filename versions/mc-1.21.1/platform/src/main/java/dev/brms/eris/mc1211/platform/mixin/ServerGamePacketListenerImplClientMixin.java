// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.ClientPacketMixinSupport;
import net.minecraft.network.protocol.common.ServerboundClientInformationPacket;
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@code PlayerLocaleChangeEvent} and {@code AsyncTabCompleteEvent}.
 *
 * <p>Locale: before the {@code ServerPlayer#updateOptions} call of {@code handleClientInformation},
 * already on the server thread. NeoForge's {@code ClientInformationUpdatedEvent} is not used
 * because it fires after the options are applied, and Paper fires its event before: a listener
 * reads the old language from the player. {@code updateOptions} itself is not the target, so login
 * and respawn fire nothing.
 *
 * <p>Completion: the head of {@code handleCustomCommandSuggestions}, on the network thread only.
 * NeoForge has no event for the request. A request the bridge takes over is cancelled here and, if
 * no plugin answers it, handled again from the server thread, which this injection lets through.
 */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = ProtectionMixinPriority.VALUE)
abstract class ServerGamePacketListenerImplClientMixin {

    @Shadow public ServerPlayer player;

    @Inject(
            method = "handleClientInformation",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerPlayer;updateOptions(Lnet/minecraft/server/level/ClientInformation;)V"),
            require = 1)
    private void eris$locale(ServerboundClientInformationPacket packet, CallbackInfo ci) {
        ClientPacketMixinSupport.Locales handler = ClientPacketMixinSupport.locales();
        if (handler == null || player instanceof FakePlayer) {
            return;
        }
        String language = packet.information().language();
        if (!language.equals(player.clientInformation().language())) {
            handler.changing(player, language);
        }
    }

    @Inject(
            method = "handleCustomCommandSuggestions",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void eris$completions(ServerboundCommandSuggestionPacket packet, CallbackInfo ci) {
        // A tiny shell: the slow path must not receive the CallbackInfo.
        if (ClientPacketMixinSupport.completions() == null) {
            return;
        }
        if (eris$intercepted(packet)) {
            ci.cancel();
        }
    }

    private boolean eris$intercepted(ServerboundCommandSuggestionPacket packet) {
        ClientPacketMixinSupport.Completions handler = ClientPacketMixinSupport.completions();
        if (handler == null || player instanceof FakePlayer || player.server.isSameThread()) {
            return false;
        }
        return handler.intercept((ServerGamePacketListenerImpl) (Object) this, player, packet);
    }
}
