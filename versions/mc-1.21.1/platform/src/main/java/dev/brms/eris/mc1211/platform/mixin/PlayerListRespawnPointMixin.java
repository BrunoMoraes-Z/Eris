// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.bridge.SpawnPointSet;
import dev.brms.eris.mc1211.platform.PlayerMomentMixinSupport;
import dev.brms.eris.mc1211.platform.RespawnChanges;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code PlayerList#respawn}. Reason (ADR-071 B5): a respawn whose bed or anchor is gone
 * drops the point, which on Paper is a change with cause {@code PLAYER_RESPAWN}. A mod that keeps
 * or drops the point by itself wins. Asked before the new player is built, so that what a handler
 * does to the player is carried over by {@code restoreFrom}; the answer is kept in a local of this
 * call, and applied where the game copies the point.
 */
@Mixin(value = PlayerList.class, priority = ProtectionMixinPriority.VALUE)
abstract class PlayerListRespawnPointMixin {

    private static final String RESPAWN =
            "respawn(Lnet/minecraft/server/level/ServerPlayer;Z"
                    + "Lnet/minecraft/world/entity/Entity$RemovalReason;)"
                    + "Lnet/minecraft/server/level/ServerPlayer;";

    /**
     * Target: NeoForge's {@code firePlayerRespawnPositionEvent}, after which the point is known and
     * {@code PlayerRespawnEvent} has run. Last, what the handlers did to the old player's inventory
     * is set aside (see {@link RespawnChanges}), before the new player copies anything.
     */
    @ModifyExpressionValue(
            method = RESPAWN,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/EventHooks;"
                                            + "firePlayerRespawnPositionEvent("
                                            + "Lnet/minecraft/server/level/ServerPlayer;"
                                            + "Lnet/minecraft/world/level/portal/"
                                            + "DimensionTransition;Z)"
                                            + "Lnet/neoforged/neoforge/event/entity/player/"
                                            + "PlayerRespawnPositionEvent;"),
            require = 1)
    private PlayerRespawnPositionEvent eris$askLostPoint(
            PlayerRespawnPositionEvent event,
            @Local(argsOnly = true) ServerPlayer old,
            @Local(argsOnly = true) boolean keepEverything,
            @Share("eris$lostPoint") LocalRef<PlayerMomentMixinSupport.Spawn> answer) {
        PlayerMomentMixinSupport.Handler hook = PlayerMomentMixinSupport.handler();
        if (hook == null
                || event.copyOriginalSpawnPosition()
                || old.getRespawnPosition() == null
                || !event.getOriginalDimensionTransition().missingRespawnBlock()
                || !PlayerMomentMixinSupport.real(old)) {
            RespawnChanges.settle(old, event.getDimensionTransition().newLevel(), keepEverything);
            return event;
        }
        PlayerMomentMixinSupport.Spawn change =
                new PlayerMomentMixinSupport.Spawn(
                        old.getRespawnDimension(), null, 0.0F, false, false);
        change.refused = !hook.spawnPoint(old, SpawnPointSet.Cause.PLAYER_RESPAWN, change);
        answer.set(change);
        RespawnChanges.settle(old, event.getDimensionTransition().newLevel(), keepEverything);
        return event;
    }

    /** Target: the {@code copyOriginalSpawnPosition} test, where the answer takes effect. */
    @ModifyExpressionValue(
            method = RESPAWN,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/entity/player/"
                                            + "PlayerRespawnPositionEvent;"
                                            + "copyOriginalSpawnPosition()Z"),
            require = 1)
    private boolean eris$applyLostPoint(
            boolean copy,
            @Local(ordinal = 1) ServerPlayer fresh,
            @Share("eris$lostPoint") LocalRef<PlayerMomentMixinSupport.Spawn> answer) {
        PlayerMomentMixinSupport.Spawn change = answer.get();
        if (copy || change == null) {
            return copy;
        }
        // Refused: the point the player has now is copied, one a handler set included, as Paper.
        if (change.refused) {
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

    /**
     * The new player is in the player list here and nothing of anybody else has run with it there:
     * no listener of the respawn event can keep it from its plugin wrapper, or hand the wrapper a
     * player a later respawn replaced (ADR-009 Amendment J).
     */
    @WrapOperation(
            method = RESPAWN,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerPlayer;initInventoryMenu()V"),
            require = 1)
    private void eris$placed(ServerPlayer player, Operation<Void> original) {
        PlayerMomentMixinSupport.placed(player);
        original.call(player);
    }
}
