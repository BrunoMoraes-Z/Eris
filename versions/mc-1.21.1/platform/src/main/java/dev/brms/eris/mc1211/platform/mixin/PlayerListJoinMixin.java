// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.ErisJoinState;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: the single {@code broadcastSystemMessage(Component, boolean)} call of {@code
 * PlayerList#placeNewPlayer} (the "joined the game" line, source line 219 in NeoForge 21.1.268),
 * and the end of that method. Reason (ADR-034 B): the game broadcasts the line before {@code
 * players.add}, so the joiner never sees it and a plugin cannot change it. While plugins subscribe
 * to the join hook the line is held and delivered by the {@code PlayerLoggedInEvent} listener of
 * Eris after the hook ran; otherwise the original call runs untouched. {@code require = 0}
 * (ADR-031): a mod that replaces the call leaves the vanilla line, and the start-up self check logs
 * one WARN.
 */
@Mixin(value = PlayerList.class, priority = 1000)
abstract class PlayerListJoinMixin {

    @WrapOperation(
            method = "placeNewPlayer",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"),
            require = 0)
    private void eris$joinMessage(
            PlayerList list,
            Component message,
            boolean overlay,
            Operation<Void> original,
            @Local(argsOnly = true) ServerPlayer player) {
        if (!PlatformHooks.JOIN.active()) {
            original.call(list, message, overlay);
            return;
        }
        ErisJoinState.holdJoin(player, message);
    }

    // The line is still held when the listener did not run (hook threw, shutdown): send it so a
    // message is never lost and the entry never leaks.
    @Inject(method = "placeNewPlayer", at = @At("RETURN"), require = 0)
    private void eris$flushJoin(
            Connection connection,
            ServerPlayer player,
            CommonListenerCookie cookie,
            CallbackInfo ci) {
        if (!PlatformHooks.JOIN.active()) {
            return;
        }
        ErisJoinState.flushJoin((PlayerList) (Object) this, player);
    }
}
