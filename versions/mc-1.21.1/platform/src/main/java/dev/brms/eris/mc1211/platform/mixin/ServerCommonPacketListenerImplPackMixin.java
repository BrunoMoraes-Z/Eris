// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.InputMixinSupport;
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: the end of {@code handleResourcePackResponse}, where Paper raises {@code
 * PlayerResourcePackStatusEvent}: after a required pack that was declined kicked the player. Only
 * the play phase is asked; the configuration phase has no player to name.
 */
@Mixin(value = ServerCommonPacketListenerImpl.class, priority = ProtectionMixinPriority.VALUE)
abstract class ServerCommonPacketListenerImplPackMixin {

    @Inject(method = "handleResourcePackResponse", at = @At("TAIL"), require = 1)
    private void eris$packStatus(ServerboundResourcePackPacket packet, CallbackInfo ci) {
        InputMixinSupport.PackStatuses handler = InputMixinSupport.packStatuses();
        if (handler != null
                && (Object) this instanceof ServerGamePacketListenerImpl game
                && !(game.player instanceof FakePlayer)) {
            handler.answered(game.player, packet);
        }
    }
}
