// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dev.brms.eris.mc1211.platform.OrderProbe;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Test only: the shape of Supplementaries' {@code FireBlockMixin} (a value hook on {@code
 * getIgniteOdds} sharing a flag with a {@code @WrapOperation} of the fire spread {@code setBlock})
 * at a higher Mixin priority than the Eris fire hook. Applied only with {@code
 * eris.test.mixinProbe}; it records only while {@link OrderProbe#FIRE_ARMED}.
 */
@Mixin(value = FireBlock.class, priority = 2_000_000)
abstract class OrderProbeFireHighMixin {

    @ModifyExpressionValue(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/FireBlock;getIgniteOdds(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)I"),
            require = 1)
    private int probe$oddsHigh(int odds, @Share("probeFlag") LocalBooleanRef flag) {
        flag.set(true);
        return odds;
    }

    @WrapOperation(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z",
                            ordinal = 1),
            require = 1)
    private boolean probe$spreadHigh(
            ServerLevel level,
            BlockPos pos,
            BlockState state,
            int flags,
            Operation<Boolean> original,
            @Share("probeFlag") LocalBooleanRef flag) {
        if (!OrderProbe.FIRE_ARMED) {
            return original.call(level, pos, state, flags);
        }
        OrderProbe.TRACE.add("FireHigh:enter:" + flag.get());
        boolean placed = original.call(level, pos, state, flags);
        OrderProbe.TRACE.add("FireHigh:exit:" + placed);
        return placed;
    }
}
