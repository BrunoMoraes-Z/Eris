// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.brigadier.suggestion.Suggestions;
import dev.brms.eris.mc1211.platform.ClientPacketMixinSupport;
import dev.brms.eris.mc1211.platform.InputMixinSupport;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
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
 * {@code PlayerClientOptionsChangeEvent} (ADR-071 track A1), {@code PlayerLocaleChangeEvent},
 * {@code AsyncTabCompleteEvent} and {@code AsyncPlayerSendSuggestionsEvent}.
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
 *
 * <p>Offered suggestions (ADR-070): the {@code thenAccept} of {@code
 * handleCustomCommandSuggestions}, whose consumer limits the list to 1000 and sends the packet.
 * NeoForge has no event for it. The consumer is wrapped rather than the send inside it, so plugins
 * see the whole list, as on Paper, and an untouched list reaches the game's own code. With no
 * subscriber the game's consumer is passed on as it is.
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
        // Paper's order in updateOptions: the settings and main hand events, then the locale.
        InputMixinSupport.Options options = InputMixinSupport.options();
        if (options != null && !(player instanceof FakePlayer)) {
            options.changing(player, packet.information());
        }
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

    @WrapOperation(
            method = "handleCustomCommandSuggestions",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Ljava/util/concurrent/CompletableFuture;thenAccept(Ljava/util/function/Consumer;)Ljava/util/concurrent/CompletableFuture;"),
            require = 1)
    private CompletableFuture<Void> eris$offer(
            CompletableFuture<Suggestions> future,
            Consumer<Suggestions> send,
            Operation<CompletableFuture<Void>> original,
            @Local(argsOnly = true) ServerboundCommandSuggestionPacket packet) {
        ClientPacketMixinSupport.Offers handler = ClientPacketMixinSupport.offers();
        if (handler == null || player instanceof FakePlayer) {
            return original.call(future, send);
        }
        return original.call(future, handler.offering(player, packet.getCommand(), send));
    }

    private boolean eris$intercepted(ServerboundCommandSuggestionPacket packet) {
        ClientPacketMixinSupport.Completions handler = ClientPacketMixinSupport.completions();
        if (handler == null || player instanceof FakePlayer || player.server.isSameThread()) {
            return false;
        }
        return handler.intercept((ServerGamePacketListenerImpl) (Object) this, player, packet);
    }
}
