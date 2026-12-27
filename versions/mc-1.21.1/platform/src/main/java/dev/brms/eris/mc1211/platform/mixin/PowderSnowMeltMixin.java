// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PowderSnowBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-045: a burning entity melts powder snow ({@code EntityChangeBlockEvent}). */
@Mixin(value = PowderSnowBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class PowderSnowMeltMixin {

    /**
     * Target: the {@code mayInteract} call of {@code entityInside}, reached only when the game
     * rules let it melt. Reason: answering false keeps the snow. It drops nothing, so no drop or
     * destroy protection stops it. The game still clears the fire flag, which the entity's own tick
     * sets again while it burns.
     */
    @ModifyExpressionValue(
            method = "entityInside",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;mayInteract(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$melt(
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
