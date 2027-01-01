// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.bridge.SpawnPointSet;
import dev.brms.eris.mc1211.platform.PlayerMomentMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code copyOriginalSpawnPosition} test of {@code PlayerList#respawn}. Reason (ADR-071
 * B5): a respawn whose bed or anchor is gone drops the point, which on Paper is a change with cause
 * {@code PLAYER_RESPAWN}. A mod that keeps or drops the point by itself wins.
 */
@Mixin(value = PlayerList.class, priority = ProtectionMixinPriority.VALUE)
abstract class PlayerListRespawnPointMixin {

    @ModifyExpressionValue(
            method =
                    "respawn(Lnet/minecraft/server/level/ServerPlayer;Z"
                            + "Lnet/minecraft/world/entity/Entity$RemovalReason;)"
                            + "Lnet/minecraft/server/level/ServerPlayer;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/entity/player/"
                                            + "PlayerRespawnPositionEvent;"
                                            + "copyOriginalSpawnPosition()Z"),
            require = 1)
    private boolean eris$missingPoint(
            boolean copy,
            @Local PlayerRespawnPositionEvent event,
            @Local(argsOnly = true) ServerPlayer old,
            @Local(ordinal = 1) ServerPlayer fresh) {
        PlayerMomentMixinSupport.Handler hook = PlayerMomentMixinSupport.handler();
        if (copy
                || hook == null
                || old.getRespawnPosition() == null
                || !event.getOriginalDimensionTransition().missingRespawnBlock()
                || !PlayerMomentMixinSupport.real(old)) {
            return copy;
        }
        PlayerMomentMixinSupport.Spawn change =
                new PlayerMomentMixinSupport.Spawn(
                        old.getRespawnDimension(), null, 0.0F, false, false);
        if (!hook.spawnPoint(old, SpawnPointSet.Cause.PLAYER_RESPAWN, change)) {
            return true;
        }
        if (change.position != null) {
            PlayerMomentMixinSupport.copying(1);
            try {
                fresh.setRespawnPosition(
                        change.dimension, change.position, change.angle, change.forced, false);
            } finally {
                PlayerMomentMixinSupport.copying(-1);
            }
        }
        return false;
    }
}
