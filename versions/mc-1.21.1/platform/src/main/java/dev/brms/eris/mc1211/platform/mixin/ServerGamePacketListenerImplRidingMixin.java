// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.RidingMixinSupport;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: the head of the handlers of the player packets that can take an entity off what it rides
 * (interact, use item on a block, use item, player command). Reason: each one gives a protection
 * plugin's refusal a new budget (ADR-062), so that clicking many times in one tick does not get
 * round it, while a mod that asks again from inside one click stays bounded. The handlers first run
 * on the network thread and are re-queued, so only the server thread counts. Nothing is changed.
 */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = ProtectionMixinPriority.VALUE)
abstract class ServerGamePacketListenerImplRidingMixin {

    @Shadow public ServerPlayer player;

    @Inject(method = "handleInteract", at = @At("HEAD"), require = 1)
    private void eris$interact(ServerboundInteractPacket packet, CallbackInfo ci) {
        eris$playerPacket();
    }

    @Inject(method = "handleUseItemOn", at = @At("HEAD"), require = 1)
    private void eris$useItemOn(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
        eris$playerPacket();
    }

    @Inject(method = "handleUseItem", at = @At("HEAD"), require = 1)
    private void eris$useItem(ServerboundUseItemPacket packet, CallbackInfo ci) {
        eris$playerPacket();
    }

    @Inject(method = "handlePlayerCommand", at = @At("HEAD"), require = 1)
    private void eris$playerCommand(ServerboundPlayerCommandPacket packet, CallbackInfo ci) {
        eris$playerPacket();
    }

    @Unique
    private void eris$playerPacket() {
        if (RidingMixinSupport.dismount() != null && player.server.isSameThread()) {
            RidingMixinSupport.playerPacket();
        }
    }
}
