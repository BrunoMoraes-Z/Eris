// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.OrderProbe;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.StandingAndWallBlockItem;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Test only: {@link OrderProbeCanPlaceMixin} for the check of a torch or a sign (ADR-071 B6).
 * Applied only with {@code eris.test.mixinProbe}.
 */
@Mixin(StandingAndWallBlockItem.class)
abstract class OrderProbeStandingPlaceMixin {

    @WrapOperation(
            method = "getPlacementState",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/LevelReader;isUnobstructed(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Z"),
            require = 1)
    private boolean probe$unobstructed(
            LevelReader reader,
            BlockState state,
            BlockPos pos,
            CollisionContext collision,
            Operation<Boolean> original) {
        boolean free = original.call(reader, state, pos, collision);
        return !OrderProbe.PLACE_REFUSED && free;
    }
}
