// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.SpawnPointSet;
import dev.brms.eris.mc1211.platform.PlayerMomentMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code setRespawnPosition} call of {@code RespawnAnchorBlock#useWithoutItem}. Reason
 * (ADR-071 B5): the change has cause {@code RESPAWN_ANCHOR}.
 */
@Mixin(value = RespawnAnchorBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class RespawnAnchorSpawnCauseMixin {

    @WrapOperation(
            method = "useWithoutItem",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerPlayer;setRespawnPosition("
                                            + "Lnet/minecraft/resources/ResourceKey;"
                                            + "Lnet/minecraft/core/BlockPos;FZZ)V"),
            require = 1)
    private void eris$cause(
            ServerPlayer player,
            ResourceKey<Level> dimension,
            BlockPos pos,
            float angle,
            boolean forced,
            boolean notify,
            Operation<Void> original) {
        PlayerMomentMixinSupport.note(player, SpawnPointSet.Cause.RESPAWN_ANCHOR);
        try {
            original.call(player, dimension, pos, angle, forced, notify);
        } finally {
            PlayerMomentMixinSupport.forget(player);
        }
    }
}
