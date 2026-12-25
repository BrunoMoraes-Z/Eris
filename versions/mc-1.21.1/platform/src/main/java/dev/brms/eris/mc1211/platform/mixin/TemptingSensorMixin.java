// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.TargetMixinSupport;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.sensing.TemptingSensor;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-052 temptation of brain mobs (reason {@code TEMPT}). */
@Mixin(value = TemptingSensor.class, priority = ProtectionMixinPriority.VALUE)
abstract class TemptingSensorMixin {

    /**
     * Target: the memory write in {@code TemptingSensor#doTick}. Reason: a plugin may refuse the
     * temptation (the memory stays as it was) or name another player.
     */
    @WrapWithCondition(
            method =
                    "doTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/PathfinderMob;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/ai/Brain;setMemory(Lnet/minecraft/world/entity/ai/memory/MemoryModuleType;Ljava/lang/Object;)V"),
            require = 1)
    private boolean eris$tempt(
            Brain<?> brain,
            MemoryModuleType<?> type,
            Object value,
            @Local(argsOnly = true) PathfinderMob mob) {
        TargetMixinSupport.Handler handler = TargetMixinSupport.handler();
        return handler == null
                || !(value instanceof Player player)
                || handler.remembers(mob, brain, player);
    }
}
