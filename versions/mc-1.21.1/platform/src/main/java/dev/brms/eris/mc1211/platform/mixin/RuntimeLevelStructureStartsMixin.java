// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.world.RuntimeLevel;
import net.minecraft.world.level.chunk.status.ChunkStatusTasks;
import net.minecraft.world.level.chunk.status.WorldGenContext;
import net.minecraft.world.level.levelgen.WorldOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code WorldData#worldGenOptions()} call in {@code
 * ChunkStatusTasks#generateStructureStarts}. Reason (ADR-068 section 1): whether structures are
 * placed is read from the <em>server's</em> world data, and a world a plugin created has its own
 * flag. Every other level gets the original value.
 */
@Mixin(value = ChunkStatusTasks.class, priority = 1000)
abstract class RuntimeLevelStructureStartsMixin {

    @ModifyExpressionValue(
            method = "generateStructureStarts",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/storage/WorldData;worldGenOptions()"
                                            + "Lnet/minecraft/world/level/levelgen/WorldOptions;"),
            require = 1)
    private static WorldOptions eris$ownStructuresFlag(
            WorldOptions original, @Local(argsOnly = true) WorldGenContext context) {
        return context.level() instanceof RuntimeLevel level ? level.worldOptions() : original;
    }
}
