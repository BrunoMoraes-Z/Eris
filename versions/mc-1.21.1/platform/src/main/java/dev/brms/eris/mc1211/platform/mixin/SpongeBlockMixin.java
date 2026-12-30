// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import dev.brms.eris.mc1211.platform.LevelChangeMixinSupport;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SpongeBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071: a sponge is about to take water ({@code SpongeAbsorbEvent}). */
@Mixin(value = SpongeBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class SpongeBlockMixin {

    /**
     * Target: the traversal of {@code SpongeBlock#removeWaterBreadthFirstSearch}. Reason: it takes
     * the water as it walks, so the plugins are asked before it runs.
     */
    @WrapOperation(
            method = "removeWaterBreadthFirstSearch",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/core/BlockPos;breadthFirstTraversal(Lnet/minecraft/core/BlockPos;IILjava/util/function/BiConsumer;Ljava/util/function/Predicate;)I"),
            require = 1)
    private int eris$absorb(
            BlockPos start,
            int depth,
            int most,
            BiConsumer<BlockPos, Consumer<BlockPos>> neighbours,
            Predicate<BlockPos> test,
            Operation<Integer> original,
            @Local(argsOnly = true) Level level) {
        LevelChangeMixinSupport.Sponge handler = LevelChangeMixinSupport.sponge();
        if (handler == null) {
            return original.call(start, depth, most, neighbours, test);
        }
        ServerLevel server = FireMixinSupport.serverLevel(level);
        if (server == null) {
            return original.call(start, depth, most, neighbours, test);
        }
        return handler.absorb(
                server,
                start,
                new LevelChangeMixinSupport.Traversal() {
                    @Override
                    public Predicate<BlockPos> own() {
                        return test;
                    }

                    @Override
                    public int run(Predicate<BlockPos> with) {
                        return original.call(start, depth, most, neighbours, with);
                    }
                });
    }
}
