// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Target: {@code Biome#getTemperature(BlockPos)} (private). Reason: Bukkit's {@code
 * ChunkSnapshot#getRawBiomeTemperature} is that height-adjusted temperature (ADR-022 Amendment E).
 * An invoker, not an access transformer: widening the method is visible to other mods' Mixins, and
 * ModernFix replaces it with a private {@code @Overwrite}, which then logs a static binding warning
 * on a server without plugins (a mod built without {@code conformVisibility} would fail to apply).
 * The invoker leaves the method private and injects into no call site.
 */
@Mixin(value = Biome.class, priority = 1000)
public interface BiomeAccess {

    @Invoker("getTemperature")
    float eris$getTemperature(BlockPos pos);
}
