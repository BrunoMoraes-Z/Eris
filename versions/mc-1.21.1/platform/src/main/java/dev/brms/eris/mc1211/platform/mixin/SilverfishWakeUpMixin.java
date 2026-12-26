// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Silverfish;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-045: a silverfish wakes the ones hidden in blocks ({@code EntityChangeBlockEvent}). */
@Mixin(
        targets = "net.minecraft.world.entity.monster.Silverfish$SilverfishWakeUpFriendsGoal",
        priority = ProtectionMixinPriority.VALUE)
abstract class SilverfishWakeUpMixin {

    @Shadow @Final private Silverfish silverfish;

    /**
     * Target: the {@code destroyBlock} call of {@code SilverfishWakeUpFriendsGoal#tick}. Reason: a
     * refusal keeps the infested block.
     */
    @WrapWithCondition(
            method = "tick()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;destroyBlock(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$silverfishBreak(Level level, BlockPos pos, boolean drop, Entity entity) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.change();
        return handler == null
                || !EntityWorldMixinSupport.removalRefused(
                        handler, level, silverfish, pos, level.getBlockState(pos));
    }

    /**
     * Target: the {@code setBlock} call of {@code SilverfishWakeUpFriendsGoal#tick}, taken with mob
     * griefing off. Reason: a refusal keeps the infested block.
     */
    @WrapWithCondition(
            method = "tick()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 1)
    private boolean eris$silverfishRestore(Level level, BlockPos pos, BlockState host, int flags) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.change();
        return handler == null
                || !EntityWorldMixinSupport.changeRefused(handler, level, silverfish, pos, host);
    }
}
