// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import dev.brms.eris.mc1211.platform.SpawnerSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BaseSpawner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 track A3, {@code SpawnerSpawnEvent}. Target: the addition of the entity a mob spawner
 * made. Reason: the spawn hook needs the reason and the block of the spawner. Runs when a spawner
 * spawns, and only sets two fields.
 */
@Mixin(value = BaseSpawner.class, priority = ProtectionMixinPriority.VALUE)
abstract class BaseSpawnerSpawnMixin {

    @WrapOperation(
            method =
                    "serverTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;tryAddFreshEntityWithPassengers(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$add(
            ServerLevel level,
            Entity entity,
            Operation<Boolean> original,
            @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) BlockPos pos) {
        // Without a plugin listening for spawns nothing is noted.
        if (!PluginSpawnRefusal.armed()) {
            return original.call(level, entity);
        }
        SpawnerSupport.Note outer = SpawnerSupport.begin(entity, level, pos, false);
        try {
            boolean added = original.call(level, entity);
            return added;
        } finally {
            SpawnerSupport.end(outer);
        }
    }
}
