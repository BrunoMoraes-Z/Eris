// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.GameplayMixinSupport;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundSignUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.FilteredText;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: the head of {@code ServerGamePacketListenerImpl#updateSignText}. Reason: NeoForge has no
 * event for a player finishing a sign edit, and Bukkit's {@code SignChangeEvent} must be able to
 * veto or rewrite the text. The method runs on the server thread (the packet handler re-queues it).
 * With no plugin listening the field read returns at once; otherwise the handler answers with the
 * lines to store (the Mixin then performs the original update itself with them) or an empty list
 * for a cancel, in which case the sign is sent to the client again as the game does after an edit.
 */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = 1)
abstract class ServerGamePacketListenerImplSignMixin {

    @Shadow public ServerPlayer player;

    @SuppressWarnings("deprecation") // Level#hasChunkAt is what the original method calls
    @Inject(method = "updateSignText", at = @At("HEAD"), cancellable = true, require = 1)
    private void eris$sign(
            ServerboundSignUpdatePacket packet, List<FilteredText> lines, CallbackInfo ci) {
        GameplayMixinSupport.Handler handler = GameplayMixinSupport.handler();
        if (handler == null || !player.server.isSameThread() || lines.size() != 4) {
            return;
        }
        BlockPos pos = packet.getPos();
        var level = player.serverLevel();
        if (!level.hasChunkAt(pos)
                || !(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
            return;
        }
        List<String> raw = new ArrayList<>(4);
        for (FilteredText line : lines) {
            raw.add(line.raw());
        }
        List<String> result = handler.sign(player, pos, packet.isFrontText(), raw);
        if (result == null) {
            return;
        }
        ci.cancel();
        player.resetLastActionTime();
        if (result.isEmpty()) {
            var state = level.getBlockState(pos);
            level.sendBlockUpdated(pos, state, state, 3);
            return;
        }
        // Do what updateSignText does (editor and wax checks, one update), with the components the
        // plugin chose instead of the plain text the client sent.
        if (sign.isWaxed() || !player.getUUID().equals(sign.getPlayerWhoMayEdit())) {
            sign.updateSignText(player, packet.isFrontText(), lines);
            return;
        }
        List<net.minecraft.network.chat.Component> components = new ArrayList<>(4);
        for (String json : result) {
            var component =
                    net.minecraft.network.chat.Component.Serializer.fromJson(
                            json, level.registryAccess());
            components.add(
                    component == null ? net.minecraft.network.chat.Component.empty() : component);
        }
        sign.updateText(
                text -> {
                    for (int i = 0; i < 4; i++) {
                        text = text.setMessage(i, components.get(i));
                    }
                    return text;
                },
                packet.isFrontText());
        sign.setAllowedPlayerEditor(null);
        level.sendBlockUpdated(pos, level.getBlockState(pos), level.getBlockState(pos), 3);
    }
}
