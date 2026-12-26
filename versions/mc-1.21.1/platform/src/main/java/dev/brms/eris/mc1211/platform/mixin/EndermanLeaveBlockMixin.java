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

/** ADR-045: an enderman puts its block down ({@code EntityChangeBlockEvent}). */
@Mixin(
        targets = "net.minecraft.world.entity.monster.EnderMan$EndermanLeaveBlockGoal",
        priority = ProtectionMixinPriority.VALUE)
abstract class EndermanLeaveBlockMixin {

    @Shadow @Final private EnderMan enderman;

    /**
     * Target: the {@code EventHooks#onBlockPlace} call of {@code EndermanLeaveBlockGoal#tick}.
     * Reason: what the game tests before it places; true means "cancelled", and the enderman keeps
     * the block.
     */
    @ModifyExpressionValue(
            method = "tick()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/EventHooks;onBlockPlace(Lnet/minecraft/world/entity/Entity;Lnet/neoforged/neoforge/common/util/BlockSnapshot;Lnet/minecraft/core/Direction;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$endermanLeave(
            boolean cancelled,
            @Local(ordinal = 0) BlockPos pos,
            @Local(ordinal = 2) BlockState carried) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.change();
        if (handler == null || cancelled) {
            return cancelled;
        }
        return EntityWorldMixinSupport.changeRefused(
                handler, enderman.level(), enderman, pos, carried);
    }
}
