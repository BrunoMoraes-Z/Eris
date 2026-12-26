// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.BoneMealSupport;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.grower.TreeGrower;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-064: a sapling grows ({@code StructureGrowEvent}), by itself or through a mod that calls
 * {@code growTree}. Inside bone meal the bone meal site decides.
 */
@Mixin(value = TreeGrower.class, priority = ProtectionMixinPriority.VALUE)
abstract class TreeGrowerMixin {

    /**
     * Target: the first {@code place} call of {@code TreeGrower#growTree}. Reason: a tree of four
     * saplings.
     */
    @WrapOperation(
            method = "growTree",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/levelgen/feature/ConfiguredFeature;place(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/chunk/ChunkGenerator;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)Z",
                            ordinal = 0),
            require = 1)
    private boolean eris$mega(
            ConfiguredFeature<?, ?> feature,
            WorldGenLevel world,
            ChunkGenerator generator,
            RandomSource random,
            BlockPos origin,
            Operation<Boolean> original,
            @Local(argsOnly = true) BlockPos pos,
            @Local(argsOnly = true) BlockState sapling) {
        if (BoneMealSupport.applying()) {
            boolean placed = original.call(feature, world, generator, random, origin);
            if (!placed) {
                BoneMealSupport.notGrown();
            }
            return placed;
        }
        BoneMealSupport.Trees trees = BoneMealSupport.trees();
        ServerLevel level =
                trees == null || !trees.wants(true, false) || !(world instanceof ServerLevel server)
                        ? null
                        : FireMixinSupport.serverLevel((Level) server);
        if (level == null) {
            return original.call(feature, world, generator, random, origin);
        }
        return trees.natural(
                level,
                pos,
                sapling,
                List.of(origin, origin.east(), origin.south(), origin.east().south()),
                feature,
                () -> original.call(feature, world, generator, random, origin));
    }

    /** Target: the second {@code place} call of the same method. Reason: a tree of one sapling. */
    @WrapOperation(
            method = "growTree",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/levelgen/feature/ConfiguredFeature;place(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/chunk/ChunkGenerator;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)Z",
                            ordinal = 1),
            require = 1)
    private boolean eris$single(
            ConfiguredFeature<?, ?> feature,
            WorldGenLevel world,
            ChunkGenerator generator,
            RandomSource random,
            BlockPos origin,
            Operation<Boolean> original,
            @Local(argsOnly = true) BlockPos pos,
            @Local(argsOnly = true) BlockState sapling) {
        if (BoneMealSupport.applying()) {
            boolean placed = original.call(feature, world, generator, random, origin);
            if (!placed) {
                BoneMealSupport.notGrown();
            }
            return placed;
        }
        BoneMealSupport.Trees trees = BoneMealSupport.trees();
        ServerLevel level =
                trees == null || !trees.wants(true, false) || !(world instanceof ServerLevel server)
                        ? null
                        : FireMixinSupport.serverLevel((Level) server);
        if (level == null) {
            return original.call(feature, world, generator, random, origin);
        }
        return trees.natural(
                level,
                pos,
                sapling,
                List.of(pos.immutable()),
                feature,
                () -> original.call(feature, world, generator, random, origin));
    }
}
