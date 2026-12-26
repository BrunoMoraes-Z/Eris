// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.TurtleEggBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-045: an entity tramples turtle eggs ({@code EntityInteractEvent}, or {@code
 * PlayerInteractEvent} with {@code PHYSICAL}). A use only, as on Paper.
 */
@Mixin(value = TurtleEggBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class TurtleEggMixin {

    /**
     * Target: the {@code is(TURTLE_EGG)} test of {@code TurtleEggBlock#destroyEgg}, made after the
     * roll. Reason: a refusal keeps the eggs.
     */
    @ModifyExpressionValue(
            method =
                    "destroyEgg(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;I)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/state/BlockState;is(Lnet/minecraft/world/level/block/Block;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$trampleEgg(
            boolean egg,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos,
            @Local(argsOnly = true) Entity entity) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.use();
        if (handler == null || !egg) {
            return egg;
        }
        return !EntityWorldMixinSupport.useRefused(handler, level, entity, pos);
    }
}
