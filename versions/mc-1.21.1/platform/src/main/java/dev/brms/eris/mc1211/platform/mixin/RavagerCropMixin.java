// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-045: a ravager eats a crop ({@code EntityChangeBlockEvent}). */
@Mixin(value = CropBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class RavagerCropMixin {

    /**
     * Target: the {@code canEntityGrief} call of {@code CropBlock#entityInside}, made only for a
     * ravager. Reason: the game's last test before it destroys the crop.
     */
    @ModifyExpressionValue(
            method =
                    "entityInside(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/EventHooks;canEntityGrief(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$ravagerCrop(
            boolean allowed,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos,
            @Local(argsOnly = true) Entity entity) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.change();
        if (handler == null || !allowed) {
            return allowed;
        }
        return !EntityWorldMixinSupport.changeRefused(
                handler, level, entity, pos, Blocks.AIR.defaultBlockState());
    }
}
