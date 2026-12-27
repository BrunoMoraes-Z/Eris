// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** ADR-064: farmland turns to dirt, trampled or dried out ({@code BlockFadeEvent}). */
@Mixin(value = FarmBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class FarmFadeMixin {

    /**
     * Target: the head of {@code FarmBlock#turnToDirt}. Reason: entities are pushed up before the
     * write, so the whole method is skipped on a refusal.
     */
    @Inject(method = "turnToDirt", at = @At("HEAD"), cancellable = true, require = 1)
    private static void eris$turnToDirt(
            Entity entity, BlockState state, Level level, BlockPos pos, CallbackInfo ci) {
        if (GrowthMixinSupport.fadeRefused(level, pos, Blocks.DIRT.defaultBlockState())) {
            ci.cancel();
        }
    }
}
