// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.TrackerMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: the head of {@code ChunkMap$TrackedEntity#updatePlayer}. Reason: Bukkit's {@code
 * Player#hidePlayer} must hold while the viewer leaves and re-enters range or the target rejoins;
 * the game pairs an entity with every viewer in range on each update and has no per-viewer veto.
 * The injection skips the update for a hidden viewer and does nothing otherwise. With nobody hidden
 * the handler is null and the Mixin returns after one volatile read.
 */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity", priority = 1)
abstract class ChunkMapTrackedEntityMixin {

    @Shadow private Entity entity;

    @Inject(method = "updatePlayer", at = @At("HEAD"), cancellable = true, require = 1)
    private void eris$hidden(ServerPlayer viewer, CallbackInfo ci) {
        // A tiny shell: it inlines, so with nobody hidden the CallbackInfo never escapes.
        if (TrackerMixinSupport.handler() == null) {
            return;
        }
        eris$hiddenSlow(viewer, ci);
    }

    private void eris$hiddenSlow(ServerPlayer viewer, CallbackInfo ci) {
        TrackerMixinSupport.Handler handler = TrackerMixinSupport.handler();
        if (handler != null && handler.hidden(viewer, entity)) {
            ci.cancel();
        }
    }
}
