// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.ChunkMixinSupport;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-070 track K. Target: the forget packet of {@code PlayerChunkSender#dropChunk}. Reason: {@code
 * PlayerChunkUnloadEvent}; NeoForge's {@code ChunkWatchEvent.UnWatch} also comes for chunks that
 * were never sent.
 */
@Mixin(value = PlayerChunkSender.class, priority = ProtectionMixinPriority.VALUE)
abstract class PlayerChunkSenderDropMixin {

    @WrapOperation(
            method =
                    "dropChunk(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/ChunkPos;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;send(Lnet/minecraft/network/protocol/Packet;)V"),
            require = 1)
    private void eris$dropped(
            ServerGamePacketListenerImpl connection,
            Packet<?> packet,
            Operation<Void> original,
            ServerPlayer player,
            ChunkPos pos) {
        original.call(connection, packet);
        ChunkMixinSupport.Handler handler = ChunkMixinSupport.handler();
        if (handler != null) {
            handler.chunkDropped(player, pos);
        }
    }
}
