// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SnifferEggBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** ADR-064: a sniffer egg cracks ({@code BlockGrowEvent}) or hatches ({@code BlockFadeEvent}). */
@Mixin(value = SnifferEggBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class SnifferEggHatchMixin {

    /**
     * Target: the head of {@code SnifferEggBlock#tick}. Reason: the sound comes first and no tested
     * value skips both branches. A refused egg schedules the tick {@code onPlace} would, or it
     * never hatches.
     */
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true, require = 1)
    private void eris$hatch(
            BlockState state,
            ServerLevel level,
            BlockPos pos,
            RandomSource random,
            CallbackInfo ci) {
        if (FireMixinSupport.serverLevel((Level) level) == null) {
            return;
        }
        int hatch = state.getValue(SnifferEggBlock.HATCH);
        boolean refused;
        if (hatch < 2) {
            GrowthMixinSupport.Grow grow = GrowthMixinSupport.grow();
            refused =
                    grow != null
                            && GrowthMixinSupport.growRefused(
                                    grow,
                                    level,
                                    pos,
                                    state.setValue(SnifferEggBlock.HATCH, hatch + 1));
        } else {
            refused = GrowthMixinSupport.removalRefused(level, pos);
        }
        if (refused) {
            int delay = (SnifferEggBlock.hatchBoost(level, pos) ? 12000 : 24000) / 3;
            level.scheduleTick(pos, (Block) (Object) this, delay + level.random.nextInt(300));
            ci.cancel();
        }
    }

    /**
     * Target: the {@code setBlock} of the same method. Reason: writes the state a plugin edited.
     */
    @WrapWithCondition(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 1)
    private boolean eris$crack(ServerLevel level, BlockPos pos, BlockState state, int flags) {
        return GrowthMixinSupport.takeEdit(level, pos, flags);
    }
}
