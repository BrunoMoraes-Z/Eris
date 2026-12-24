// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-045: an enderman takes a block ({@code EntityChangeBlockEvent}). */
@Mixin(
        targets = "net.minecraft.world.entity.monster.EnderMan$EndermanTakeBlockGoal",
        priority = ProtectionMixinPriority.VALUE)
abstract class EndermanTakeBlockMixin {

    @Shadow @Final private EnderMan enderman;

    /**
     * Target: the {@code is(ENDERMAN_HOLDABLE)} test of {@code EndermanTakeBlockGoal#tick}. Reason:
     * the last test before the block is removed, together with the line of sight already computed.
     */
    @ModifyExpressionValue(
            method = "tick()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/state/BlockState;is(Lnet/minecraft/tags/TagKey;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$endermanTake(
            boolean holdable,
            @Local BlockPos pos,
            @Local BlockState state,
            @Local boolean inSight) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.change();
        if (handler == null || !holdable || !inSight) {
            return holdable;
        }
        return !EntityWorldMixinSupport.removalRefused(
                handler, enderman.level(), enderman, pos, state);
    }
}
