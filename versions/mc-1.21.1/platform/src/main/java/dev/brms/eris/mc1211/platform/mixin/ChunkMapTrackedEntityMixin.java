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
        // A tiny shell: it inlines, so the CallbackInfo never escapes.
        if (TrackerMixinSupport.handler() == null) {
            return;
        }
        // The slow path must not receive the CallbackInfo: it is not inlined, so passing it makes
        // it escape on every call while a handler is installed (24 B per call; found by the
        // stability track). It answers whether to cancel instead.
        if (eris$hiddenSlow(viewer)) {
            ci.cancel();
        }
    }

    /** Returns true when the update must be skipped. */
    private boolean eris$hiddenSlow(ServerPlayer viewer) {
        TrackerMixinSupport.Handler handler = TrackerMixinSupport.handler();
        return handler != null && handler.hidden(viewer, entity);
    }
}
