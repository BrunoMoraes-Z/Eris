// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import dev.brms.eris.mc1211.platform.SpawnerSupport;
import net.minecraft.server.commands.SummonCommand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 track A3, the reason of a spawn. Target: the addition of the entity {@code /summon} made.
 * Reason: Paper says {@code COMMAND} for it, also for an armor stand or a mob with data, which the
 * game never finalizes.
 */
@Mixin(value = SummonCommand.class, priority = ProtectionMixinPriority.VALUE)
abstract class SummonCommandSpawnMixin {

    @WrapOperation(
            method =
                    "createEntity(Lnet/minecraft/commands/CommandSourceStack;Lnet/minecraft/core/Holder$Reference;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/nbt/CompoundTag;Z)Lnet/minecraft/world/entity/Entity;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;tryAddFreshEntityWithPassengers(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private static boolean eris$add(ServerLevel level, Entity entity, Operation<Boolean> original) {
        if (!PluginSpawnRefusal.armed()) {
            return original.call(level, entity);
        }
        SpawnerSupport.Note outer = SpawnerSupport.begin(entity, level, null, false);
        try {
            return original.call(level, entity);
        } finally {
            SpawnerSupport.end(outer);
        }
    }
}
