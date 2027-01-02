// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.PhysicsMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 H1: {@code BlockPhysicsEvent} before a plant that lost its ground is removed. A refusal
 * reads as "it survives", so the shape update goes on as for a plant on good ground.
 */
@Mixin(value = BushBlock.class, priority = ProtectionMixinPriority.VALUE)
public abstract class BushBlockPhysicsMixin {

    /** Target: the survival check of {@code updateShape}; asked only after mods said no. */
    @ModifyExpressionValue(
            method = "updateShape",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/state/BlockState;canSurvive(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z"),
            order = ProtectionMixinPriority.VALUE_ORDER,
            require = 1)
    private boolean eris$physics(
            boolean survives,
            BlockState state,
            Direction direction,
            BlockState neighbour,
            LevelAccessor level,
            BlockPos pos,
            BlockPos neighbourPos) {
        if (survives) {
            return true;
        }
        PhysicsMixinSupport.Handler handler = PhysicsMixinSupport.handler();
        return handler != null
                && level instanceof Level world
                && handler.refused(world, null, pos, pos, true);
    }
}
