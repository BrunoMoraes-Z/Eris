// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.CookingMixinSupport;
import dev.brms.eris.mc1211.platform.FurnaceMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionBrewing;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-070 track B: the fuel a brewing stand takes and the brew it finishes. NeoForge's {@code
 * PotionBrewEvent.Pre} knows neither the block nor the fuel level, and a mod's cancel of it is
 * final: plugins are asked only after it.
 */
@Mixin(value = BrewingStandBlockEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class BrewingStandBlockEntityMixin {

    /**
     * Target: the first {@code ItemStack.is} of {@code serverTick}, the blaze powder test. Reason:
     * {@code BrewingStandFuelEvent}; false is the game's own branch for "no fuel". A value hook, so
     * that an idle stand, which runs the test on every tick, allocates nothing.
     */
    @ModifyExpressionValue(
            method = "serverTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/world/item/Item;)Z",
                            ordinal = 0),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static boolean eris$takeFuel(
            boolean isPowder,
            @Local(ordinal = 0) ItemStack stack,
            @Local(argsOnly = true) BrewingStandBlockEntity stand) {
        return isPowder && FurnaceMixinSupport.takeFuel(stand, stack);
    }

    /**
     * Target: the second read of {@code fuel} in {@code serverTick}, the test before a brew starts.
     * Reason: {@code BrewingStartEvent} (ADR-071 I7), asked before the fuel level is taken; 0 is
     * the game's own "no fuel".
     */
    @ModifyExpressionValue(
            method = "serverTick",
            at =
                    @At(
                            value = "FIELD",
                            target =
                                    "Lnet/minecraft/world/level/block/entity/BrewingStandBlockEntity;fuel:I",
                            opcode = Opcodes.GETFIELD,
                            ordinal = 1),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static int eris$start(int fuel, @Local(argsOnly = true) BrewingStandBlockEntity stand) {
        return CookingMixinSupport.brewFuel(stand, fuel);
    }

    /** Target: the brew time 400 of {@code serverTick}. Reason: the event's brewing time. */
    @ModifyExpressionValue(
            method = "serverTick",
            at = @At(value = "CONSTANT", args = "intValue=400"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static int eris$brewTime(int ticks) {
        return CookingMixinSupport.brewTime(ticks);
    }

    /** Target: the fuel level 20 of {@code serverTick}. Reason: the event's fuel power. */
    @ModifyExpressionValue(
            method = "serverTick",
            at = @At(value = "CONSTANT", args = "intValue=20"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static int eris$fuelPower(int power) {
        return FurnaceMixinSupport.fuelPower(power);
    }

    /** Target: the {@code shrink} of {@code serverTick}. Reason: the event may keep the fuel. */
    @WrapWithCondition(
            method = "serverTick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;shrink(I)V"),
            require = 1)
    private static boolean eris$consumeFuel(ItemStack stack, int count) {
        return FurnaceMixinSupport.consumeFuel();
    }

    /**
     * Target: the {@code setBlock} of {@code serverTick}. Reason: a plugin asked during the tick
     * may have broken the stand, and the stale state would put it back after its drops.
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
            @Local(argsOnly = true) BrewingStandBlockEntity stand) {
        return FurnaceMixinSupport.mayWriteState(stand) && original.call(level, pos, state, flags);
    }

    /**
     * Target: the value of {@code onPotionAttemptBrew} in {@code doBrew}. Reason: {@code
     * BrewEvent}, asked only when no mod answered true; true is the game's own early return, before
     * anything is taken.
     */
    @ModifyExpressionValue(
            method = "doBrew",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/EventHooks;onPotionAttemptBrew(Lnet/minecraft/core/NonNullList;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static boolean eris$brew(
            boolean refused,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos,
            @Local(argsOnly = true) NonNullList<ItemStack> items) {
        return refused || FurnaceMixinSupport.brewRefused(level, pos, items);
    }

    /** Target: the {@code mix} of {@code doBrew}. Reason: a result the event's handler changed. */
    @WrapOperation(
            method = "doBrew",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/alchemy/PotionBrewing;mix(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"),
            require = 1)
    private static ItemStack eris$result(
            PotionBrewing brewing,
            ItemStack ingredient,
            ItemStack input,
            Operation<ItemStack> original,
            @Local(ordinal = 0) int place) {
        ItemStack edited = FurnaceMixinSupport.brewed(place);
        return edited != null ? edited : original.call(brewing, ingredient, input);
    }
}
