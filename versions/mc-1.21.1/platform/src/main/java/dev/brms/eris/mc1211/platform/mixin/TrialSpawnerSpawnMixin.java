// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import dev.brms.eris.mc1211.platform.SpawnerSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 track A3, {@code TrialSpawnerSpawnEvent}. Target: the addition of the mob a trial spawner
 * made. Reason: the reason and block for the spawn hook. A mob a plugin refused is not counted by
 * the spawner, as on Paper for its event: counting it would end the trial, with its reward, without
 * a mob.
 */
@Mixin(value = TrialSpawner.class, priority = ProtectionMixinPriority.VALUE)
abstract class TrialSpawnerSpawnMixin {

    @WrapOperation(
            method =
                    "spawnMob(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;)Ljava/util/Optional;",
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
        SpawnerSupport.Note outer = SpawnerSupport.begin(entity, level, pos, true);
        try {
            boolean added = original.call(level, entity);
            // A refused join leaves the entity out; the game would still count it.
            return added && !SpawnerSupport.current().refused();
        } finally {
            SpawnerSupport.end(outer);
        }
    }
}
