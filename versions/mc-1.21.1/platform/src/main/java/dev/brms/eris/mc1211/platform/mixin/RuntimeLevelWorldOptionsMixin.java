// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.world.RuntimeLevel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.WorldOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code WorldData#worldGenOptions()} calls in the constructor of {@code ServerLevel}
 * (structure check and structure manager) and in {@code findNearestMapStructure}. Reason (ADR-068
 * section 1): they read the seed and the structures flag of the <em>server's</em> world data, and a
 * world a plugin created has its own. Every other level gets the original value. The constructor
 * has two such calls, and both must be found.
 */
@Mixin(value = ServerLevel.class, priority = 1000)
abstract class RuntimeLevelWorldOptionsMixin {

    private static final String WORLD_OPTIONS =
            "Lnet/minecraft/world/level/storage/WorldData;worldGenOptions()"
                    + "Lnet/minecraft/world/level/levelgen/WorldOptions;";

    @ModifyExpressionValue(
            method = "<init>",
            at = @At(value = "INVOKE", target = WORLD_OPTIONS),
            require = 2)
    private WorldOptions eris$optionsOfNewLevel(WorldOptions original) {
        return (Object) this instanceof RuntimeLevel level ? level.worldOptions() : original;
    }

    @ModifyExpressionValue(
            method = "findNearestMapStructure",
            at = @At(value = "INVOKE", target = WORLD_OPTIONS),
            require = 1)
    private WorldOptions eris$optionsOfSearch(WorldOptions original) {
        return (Object) this instanceof RuntimeLevel level ? level.worldOptions() : original;
    }
}
