// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.LevelChangeMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.SculkSpreader;
import net.minecraft.world.level.block.entity.SculkCatalystBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071: which level a catalyst's new charge is in; a spreader does not know. */
@Mixin(
        value = SculkCatalystBlockEntity.CatalystListener.class,
        priority = ProtectionMixinPriority.VALUE)
abstract class SculkCatalystListenerMixin {

    /** Target: the {@code addCursors} call of {@code handleGameEvent}. Reason: note the level. */
    @WrapOperation(
            method = "handleGameEvent",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/SculkSpreader;addCursors(Lnet/minecraft/core/BlockPos;I)V"),
            require = 1)
    private void eris$noteLevel(
            SculkSpreader spreader,
            BlockPos pos,
            int charge,
            Operation<Void> original,
            @Local(argsOnly = true) ServerLevel level) {
        if (LevelChangeMixinSupport.sculk() == null) {
            original.call(spreader, pos, charge);
            return;
        }
        ServerLevel before = LevelChangeMixinSupport.noteSculk(level);
        try {
            original.call(spreader, pos, charge);
        } finally {
            LevelChangeMixinSupport.noteSculk(before);
        }
    }
}
