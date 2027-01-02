// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.PhysicsMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.redstone.NeighborUpdater;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 H1: {@code BlockPhysicsEvent} where a neighbour update reaches a block. Every simple,
 * full and collected multi-neighbour update of the game passes here.
 */
@Mixin(value = NeighborUpdater.class, priority = ProtectionMixinPriority.VALUE)
public interface NeighborUpdaterPhysicsMixin {

    /**
     * Target: the {@code handleNeighborChanged} call of {@code executeUpdate}, Paper's site. A
     * wrap-with-condition, so that nothing is allocated and other mods' wrappers of the call stay.
     */
    @WrapWithCondition(
            method = "executeUpdate",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/state/BlockState;handleNeighborChanged(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;Lnet/minecraft/core/BlockPos;Z)V"),
            require = 1)
    private static boolean eris$physics(
            BlockState state,
            Level level,
            BlockPos pos,
            Block sourceBlock,
            BlockPos sourcePos,
            boolean movedByPiston) {
        PhysicsMixinSupport.Handler handler = PhysicsMixinSupport.handler();
        return handler == null || !handler.refused(level, state, pos, sourcePos, true);
    }
}
