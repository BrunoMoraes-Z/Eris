// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.MoveToBlockGoal;
import net.minecraft.world.level.block.CaveVines;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-045: a fox picks sweet berries or glow berries ({@code EntityChangeBlockEvent}). */
@Mixin(
        targets = "net.minecraft.world.entity.animal.Fox$FoxEatBerriesGoal",
        priority = ProtectionMixinPriority.VALUE)
abstract class FoxEatBerriesMixin extends MoveToBlockGoal {

    private FoxEatBerriesMixin(PathfinderMob mob) {
        super(mob, 1.0, 1);
    }

    /**
     * Target: the {@code is(SWEET_BERRY_BUSH)} test of {@code FoxEatBerriesGoal#onReachedTarget}.
     * Reason: a refusal leaves the bush; the glow berry test that follows fails on it anyway.
     */
    @ModifyExpressionValue(
            method = "onReachedTarget()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/state/BlockState;is(Lnet/minecraft/world/level/block/Block;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$sweetBerries(boolean bush, @Local BlockState state) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.change();
        if (handler == null || !bush) {
            return bush;
        }
        return !EntityWorldMixinSupport.changeRefused(
                handler, mob.level(), mob, blockPos, state.setValue(SweetBerryBushBlock.AGE, 1));
    }

    /**
     * Target: the {@code CaveVines#hasGlowBerries} test of {@code
     * FoxEatBerriesGoal#onReachedTarget}. Reason: a refusal leaves the berries on the vine.
     */
    @ModifyExpressionValue(
            method = "onReachedTarget()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/CaveVines;hasGlowBerries(Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$glowBerries(boolean berries, @Local BlockState state) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.change();
        if (handler == null || !berries) {
            return berries;
        }
        return !EntityWorldMixinSupport.changeRefused(
                handler, mob.level(), mob, blockPos, state.setValue(CaveVines.BERRIES, false));
    }
}
