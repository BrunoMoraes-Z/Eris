// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.monster.Ravager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-045: a ravager breaks leaves ({@code EntityChangeBlockEvent}). */
@Mixin(value = Ravager.class, priority = ProtectionMixinPriority.VALUE)
abstract class RavagerMixin {

    /**
     * Target: the {@code getBlock} call of {@code Ravager#aiStep}. Reason: a refusal answers air,
     * which is no leaves block, so nothing is broken there.
     */
    @ModifyExpressionValue(
            method = "aiStep()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/state/BlockState;getBlock()Lnet/minecraft/world/level/block/Block;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private Block eris$ravagerLeaves(Block block, @Local BlockPos pos, @Local BlockState state) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.change();
        if (handler == null || !(block instanceof LeavesBlock)) {
            return block;
        }
        Ravager self = (Ravager) (Object) this;
        return EntityWorldMixinSupport.removalRefused(handler, self.level(), self, pos, state)
                ? Blocks.AIR
                : block;
    }
}
