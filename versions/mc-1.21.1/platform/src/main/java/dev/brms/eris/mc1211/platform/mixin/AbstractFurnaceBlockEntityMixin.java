// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.FurnaceMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

/**
 * ADR-070 track B: the fuel a furnace lights and the experience a player takes. No NeoForge event
 * exists. A mod furnace that extends the class and uses its tick is asked too.
 */
@Mixin(value = AbstractFurnaceBlockEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class AbstractFurnaceBlockEntityMixin {

    private static final String BURN_DURATION =
            "Lnet/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity;getBurnDuration(Lnet/minecraft/world/item/ItemStack;)I";

    /**
     * Target: the {@code getBurnDuration} of {@code serverTick}. Reason: {@code FurnaceBurnEvent};
     * 0 ticks is the game's own answer for "no fuel", so nothing is consumed.
     */
    @ModifyExpressionValue(
            method = "serverTick",
            at = @At(value = "INVOKE", target = BURN_DURATION),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static int eris$burn(
            int ticks,
            @Local(argsOnly = true) AbstractFurnaceBlockEntity furnace,
            @Local(ordinal = 0) ItemStack fuel) {
        return FurnaceMixinSupport.burnTicks(furnace, fuel, ticks);
    }

    /**
     * Target: the first {@code isLit} after {@code getBurnDuration}, the test that guards the
     * consumption. Reason: {@code FurnaceBurnEvent} may light the furnace and keep the fuel.
     */
    @ModifyExpressionValue(
            method = "serverTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity;isLit()Z",
                            ordinal = 0),
            slice = @Slice(from = @At(value = "INVOKE", target = BURN_DURATION)),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static boolean eris$useFuel(
            boolean lit, @Local(argsOnly = true) AbstractFurnaceBlockEntity furnace) {
        return FurnaceMixinSupport.useFurnaceFuel(furnace, lit);
    }

    /**
     * Target: the {@code setBlock} of {@code serverTick}. Reason: a plugin asked during the tick
     * may have broken the furnace, and the stale state would put it back after its drops.
     */
    @WrapOperation(
            method = "serverTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 1)
    private static boolean eris$keepRemoved(
            Level level,
            BlockPos pos,
            BlockState state,
            int flags,
            Operation<Boolean> original,
            @Local(argsOnly = true) AbstractFurnaceBlockEntity furnace) {
        return FurnaceMixinSupport.mayWriteState(furnace)
                && original.call(level, pos, state, flags);
    }

    /**
     * Target: the {@code ExperienceOrb.award} of {@code createExperience}. Reason: {@code
     * FurnaceExtractEvent} changes the experience of each recipe.
     */
    @WrapOperation(
            method = "createExperience",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/ExperienceOrb;award(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/Vec3;I)V"),
            require = 1)
    private static void eris$experience(
            ServerLevel level, Vec3 at, int experience, Operation<Void> original) {
        original.call(level, at, FurnaceMixinSupport.experience(experience));
    }
}
