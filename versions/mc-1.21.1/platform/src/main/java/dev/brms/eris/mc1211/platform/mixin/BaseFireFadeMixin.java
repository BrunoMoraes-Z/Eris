// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-064: fire placed where it cannot burn goes out ({@code BlockFadeEvent}). */
@Mixin(value = BaseFireBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class BaseFireFadeMixin {

    /** Target: the {@code removeBlock} of {@code BaseFireBlock#onPlace}. Reason: going out. */
    @WrapWithCondition(
            method = "onPlace",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;removeBlock(Lnet/minecraft/core/BlockPos;Z)Z"),
            require = 1)
    private boolean eris$out(Level level, BlockPos pos, boolean moving) {
        return !GrowthMixinSupport.removalRefused(level, pos);
    }
}
