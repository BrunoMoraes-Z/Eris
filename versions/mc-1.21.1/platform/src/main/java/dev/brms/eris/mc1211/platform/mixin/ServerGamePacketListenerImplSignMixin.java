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

    private static final java.util.concurrent.atomic.AtomicBoolean WARNED =
            new java.util.concurrent.atomic.AtomicBoolean();

    @Inject(method = "updateSignText", at = @At("HEAD"), cancellable = true, require = 1)
    private void eris$sign(
            ServerboundSignUpdatePacket packet, List<FilteredText> lines, CallbackInfo ci) {
        // A tiny shell: the slow path must not receive the CallbackInfo (it would escape on every
        // call while a handler is installed); it answers whether to cancel.
        if (GameplayMixinSupport.handler() == null) {
            return;
        }
        if (eris$signSlow(packet, lines)) {
            ci.cancel();
        }
    }

    @SuppressWarnings("deprecation") // Level#hasChunkAt is what the original method calls
    /** Returns true when the original update must be skipped (the Mixin did it itself). */
    private boolean eris$signSlow(ServerboundSignUpdatePacket packet, List<FilteredText> lines) {
        GameplayMixinSupport.Handler handler = GameplayMixinSupport.handler();
        if (handler == null || !player.server.isSameThread() || lines.size() != 4) {
            return false;
        }
        BlockPos pos = packet.getPos();
        var level = player.serverLevel();
        if (!level.hasChunkAt(pos)
                || !(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
            return false;
        }
        // Vanilla (and Paper, verified with javap on build 133: SignBlockEntity#updateSignText)
        // checks wax and editor before anything else; the event fires only for an edit that would
        // be applied, so a stale or forged packet reaches no plugin.
        if (sign.isWaxed() || !player.getUUID().equals(sign.getPlayerWhoMayEdit())) {
            return false;
        }
        // The text the player's client shows after chat filtering, as setMessages stores it.
        List<String> shown = new ArrayList<>(4);
        for (FilteredText line : lines) {
            shown.add(player.isTextFilteringEnabled() ? line.filteredOrEmpty() : line.raw());
        }
        List<String> result = handler.sign(player, pos, packet.isFrontText(), shown);
        if (result == null) {
            return false;
        }
        List<net.minecraft.network.chat.Component> components = new ArrayList<>(4);
        if (!result.isEmpty()) {
            try {
                for (String json : result) {
                    var component =
                            net.minecraft.network.chat.Component.Serializer.fromJson(
                                    json, level.registryAccess());
                    components.add(
                            component == null
                                    ? net.minecraft.network.chat.Component.empty()
                                    : component);
                }
            } catch (com.google.gson.JsonParseException e) {
                if (WARNED.compareAndSet(false, true)) {
                    org.slf4j.LoggerFactory.getLogger("eris")
                            .warn(
                                    "A plugin gave a sign line that is not valid JSON text; the"
                                            + " player's original text is stored: {}",
                                    e.toString());
                }
                return false;
            }
        }
        player.resetLastActionTime();
        if (!result.isEmpty()) {
            sign.updateText(
                    text -> {
                        for (int i = 0; i < 4; i++) {
                            text = text.setMessage(i, components.get(i));
                        }
                        return text;
                    },
                    packet.isFrontText());
        }
        sign.setAllowedPlayerEditor(null);
        var state = level.getBlockState(pos);
        level.sendBlockUpdated(pos, state, state, 3);
        return true;
    }
}
