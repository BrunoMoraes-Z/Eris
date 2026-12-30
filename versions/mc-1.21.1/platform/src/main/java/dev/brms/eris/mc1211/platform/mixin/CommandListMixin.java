// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.brigadier.tree.RootCommandNode;
import dev.brms.eris.mc1211.platform.CommandListSupport;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.protocol.game.ClientboundCommandsPacket;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: {@code Commands#sendCommands}. Reason: {@code PlayerCommandSendEvent} and {@code
 * AsyncPlayerSendCommandsEvent} (ADR-069 track 2); no NeoForge event covers the list a client is
 * told. While a plugin listens the send is put off to a task (at login the player is not in the
 * player list yet), and hidden labels leave the copy built for that player right before the packet
 * is made. The dispatcher is never touched. With no subscriber nothing changes.
 */
@Mixin(value = Commands.class, priority = 1000)
abstract class CommandListMixin {

    @Inject(method = "sendCommands", at = @At("HEAD"), cancellable = true, require = 1)
    private void eris$defer(ServerPlayer player, CallbackInfo ci) {
        CommandListSupport.Handler handler = CommandListSupport.handler();
        if (handler != null && handler.defers(player)) {
            ci.cancel();
        }
    }

    @WrapOperation(
            method = "sendCommands",
            at =
                    @At(
                            value = "NEW",
                            target =
                                    "(Lcom/mojang/brigadier/tree/RootCommandNode;)Lnet/minecraft/network/protocol/game/ClientboundCommandsPacket;"),
            require = 1)
    private ClientboundCommandsPacket eris$edit(
            RootCommandNode<SharedSuggestionProvider> root,
            Operation<ClientboundCommandsPacket> original,
            @Local(argsOnly = true) ServerPlayer player) {
        CommandListSupport.Handler handler = CommandListSupport.handler();
        if (handler != null) {
            handler.edit(player, root);
        }
        return original.call(root);
    }
}
