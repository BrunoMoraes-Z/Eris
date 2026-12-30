// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.BlockActionMixinSupport;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.StandingAndWallBlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 B6: {@code BlockCanBuildEvent} for torches, signs, banners and heads. */
@Mixin(value = StandingAndWallBlockItem.class, priority = 500)
abstract class StandingAndWallCanBuildMixin {

    /**
     * Target: the {@code isUnobstructed} test of {@code getPlacementState}, reached once per use
     * with the chosen state. Reason: the same place Paper asks.
     */
    @WrapOperation(
            method = "getPlacementState",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/LevelReader;isUnobstructed(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Z"),
            require = 1)
    private boolean eris$canBuild(
            LevelReader reader,
            BlockState state,
            BlockPos pos,
            CollisionContext collision,
            Operation<Boolean> original,
            @Local(argsOnly = true) BlockPlaceContext context) {
        boolean buildable = original.call(reader, state, pos, collision);
        BlockActionMixinSupport.CanBuild handler = BlockActionMixinSupport.canBuild();
        if (handler == null) {
            return buildable;
        }
        ServerLevel level = FireMixinSupport.serverLevel(context.getLevel());
        return level == null
                ? buildable
                : handler.buildable(
                        level, pos, state, context.getPlayer(), context.getHand(), buildable);
    }
}
