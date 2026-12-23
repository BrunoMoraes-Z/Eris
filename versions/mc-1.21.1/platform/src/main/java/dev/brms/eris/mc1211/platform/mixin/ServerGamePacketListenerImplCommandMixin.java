// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.brigadier.ParseResults;
import dev.brms.eris.mc1211.platform.CommandMixinSupport;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.FutureChain;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-039 section 6: {@code PlayerCommandPreprocessEvent} for the command packets of a player.
 *
 * <p>Target: the {@code Commands#performCommand} call of {@code performUnsignedChatCommand} and
 * {@code performSignedChatCommand}. Reason: it is after the signed arguments were collected, so a
 * cancelled command does not leave the client's message chain ahead of the server's, and before
 * NeoForge's {@code CommandEvent}, which cannot carry a rewritten text. Mods still get that event
 * and may cancel.
 */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = ProtectionMixinPriority.VALUE)
abstract class ServerGamePacketListenerImplCommandMixin {

    @Shadow public ServerPlayer player;

    @Shadow @Final private FutureChain chatMessageChain;

    @WrapWithCondition(
            method = "performUnsignedChatCommand(Ljava/lang/String;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/commands/Commands;performCommand(Lcom/mojang/brigadier/ParseResults;Ljava/lang/String;)V"),
            require = 1)
    private boolean eris$unsignedCommand(
            Commands commands, ParseResults<CommandSourceStack> parsed, String command) {
        CommandMixinSupport.Typed handler = CommandMixinSupport.typed();
        return handler == null || CommandMixinSupport.runsTyped(handler, player, command, null);
    }

    @WrapWithCondition(
            method =
                    "performSignedChatCommand(Lnet/minecraft/network/protocol/game/ServerboundChatCommandSignedPacket;Lnet/minecraft/network/chat/LastSeenMessages;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/commands/Commands;performCommand(Lcom/mojang/brigadier/ParseResults;Ljava/lang/String;)V"),
            require = 1)
    private boolean eris$signedCommand(
            Commands commands, ParseResults<CommandSourceStack> parsed, String command) {
        CommandMixinSupport.Typed handler = CommandMixinSupport.typed();
        return handler == null
                || CommandMixinSupport.runsTyped(handler, player, command, chatMessageChain);
    }
}
