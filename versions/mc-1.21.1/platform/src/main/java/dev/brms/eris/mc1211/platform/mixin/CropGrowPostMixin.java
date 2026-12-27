// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.ChorusFlowerBlock;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-064: {@code CropGrowEvent.Post} does not announce a growth a plugin refused. The sweet berry
 * bush has its own Mixin, which reads the decision twice.
 */
@Mixin(
        value = {
            CropBlock.class,
            CocoaBlock.class,
            NetherWartBlock.class,
            StemBlock.class,
            SugarCaneBlock.class,
            CactusBlock.class,
            ChorusFlowerBlock.class
        },
        priority = ProtectionMixinPriority.VALUE)
abstract class CropGrowPostMixin {

    /**
     * Target: the {@code fireCropGrowPost} call of each {@code randomTick}. Reason: see the class.
     */
    @WrapWithCondition(
            method = "randomTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/common/CommonHooks;fireCropGrowPost(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"),
            require = 1)
    private boolean eris$post(Level level, BlockPos pos, BlockState state) {
        return !GrowthMixinSupport.takeSkipped();
    }
}
