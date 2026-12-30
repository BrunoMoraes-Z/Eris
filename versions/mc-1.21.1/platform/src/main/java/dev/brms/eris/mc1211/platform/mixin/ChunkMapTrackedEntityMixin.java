// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.EntityLifeSupport;
import dev.brms.eris.mc1211.platform.TrackerMixinSupport;
import java.util.Set;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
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

    @Shadow @Final private Set<ServerPlayerConnection> seenBy;

    /**
     * ADR-071 track A3, {@code PlayerTrackEntityEvent}. Target: {@code addPairing}, after the
     * viewer joined {@code seenBy}. Reason: as Paper, a refused viewer stays in the set, so it is
     * not asked again on every update; it receives nothing. Without a listener the support answers
     * yes.
     */
    @WrapWithCondition(
            method = "updatePlayer",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerEntity;addPairing(Lnet/minecraft/server/level/ServerPlayer;)V"),
            require = 1)
    private boolean eris$track(ServerEntity tracker, ServerPlayer viewer) {
        return EntityLifeSupport.handler() == null
                || EntityLifeSupport.tracking(this, tracker, seenBy, viewer, entity);
    }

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
