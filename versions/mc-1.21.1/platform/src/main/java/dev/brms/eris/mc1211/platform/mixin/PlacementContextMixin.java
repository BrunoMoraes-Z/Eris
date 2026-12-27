// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.BoneMealSupport;
import dev.brms.eris.mc1211.platform.PlacementFrames;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-039 and ADR-022 Amendment J: tells the place hook which hand and stack a player's placement
 * used, lets plugins be asked with the stack as it was before the use, and leaves no item behind or
 * missing when they refuse ({@link PlacementFrames}). Without a plugin that listens to placements
 * nothing is recorded and every call goes on unchanged.
 */
@Mixin(value = CommonHooks.class, priority = ProtectionMixinPriority.VALUE)
abstract class PlacementContextMixin {

    /**
     * Target: the {@code getClickedFace} call of {@code CommonHooks#onPlaceItemIntoWorld}. Reason:
     * it follows the item's use and the restore of the stack, right before the place event.
     */
    @ModifyExpressionValue(
            method =
                    "onPlaceItemIntoWorld(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/context/UseOnContext;getClickedFace()Lnet/minecraft/core/Direction;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static Direction eris$enterPlacement(
            Direction face,
            @Local(argsOnly = true) UseOnContext context,
            @Local List<BlockSnapshot> snapshots,
            @Local(ordinal = 1) ItemStack before) {
        PlacementFrames.push(context, snapshots, before);
        return face;
    }

    /**
     * Target: the {@code Item#useOn} call of {@code CommonHooks#onPlaceItemIntoWorld}. Reason: a
     * refusal has to know the inventory from before the use and what the use dropped.
     */
    @WrapOperation(
            method =
                    "onPlaceItemIntoWorld(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/Item;useOn(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;"),
            require = 1)
    private static InteractionResult eris$recordUse(
            Item item, UseOnContext context, Operation<InteractionResult> original) {
        BoneMealSupport.Use bone = BoneMealSupport.beginUse(context);
        PlacementFrames.Use use = PlacementFrames.beginUse(context);
        if (use == null && bone == null) {
            return original.call(item, context);
        }
        boolean done = false;
        try {
            InteractionResult result = original.call(item, context);
            if (bone != null) {
                BoneMealSupport.useReturned(context);
            }
            done = true;
            return result;
        } finally {
            if (use != null) {
                PlacementFrames.endUse(use);
            }
            // A use that returned keeps its mark until the placement returns.
            if (bone != null && !done) {
                BoneMealSupport.endUse(context);
            }
        }
    }

    /**
     * Target: the second {@code ItemStack#applyComponents} call of {@code
     * CommonHooks#onPlaceItemIntoWorld}, on the accepted path. Reason: it writes the live component
     * map onto itself, so it cannot bring back what the use did after that was undone for the
     * question (Paper restores the new patch there).
     */
    @WrapOperation(
            method =
                    "onPlaceItemIntoWorld(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ItemStack;applyComponents(Lnet/minecraft/core/component/DataComponentMap;)V",
                            ordinal = 1),
            require = 1)
    private static void eris$keepUse(
            ItemStack stack,
            DataComponentMap components,
            Operation<Void> original,
            @Local(argsOnly = true) UseOnContext context) {
        original.call(stack, components);
        PlacementFrames.accepted(context);
    }

    /**
     * Target: the {@code onBlockPlace} and {@code onMultiBlockPlace} calls of {@code
     * CommonHooks#onPlaceItemIntoWorld}. Reason: ADR-064, a player's bone meal is asked about after
     * NeoForge's event, from its capture; a refusal answers what a cancelled event does, so
     * NeoForge reverts and keeps the item.
     */
    @ModifyExpressionValue(
            method =
                    "onPlaceItemIntoWorld(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;",
            at = {
                @At(
                        value = "INVOKE",
                        target =
                                "Lnet/neoforged/neoforge/event/EventHooks;onBlockPlace(Lnet/minecraft/world/entity/Entity;Lnet/neoforged/neoforge/common/util/BlockSnapshot;Lnet/minecraft/core/Direction;)Z"),
                @At(
                        value = "INVOKE",
                        target =
                                "Lnet/neoforged/neoforge/event/EventHooks;onMultiBlockPlace(Lnet/minecraft/world/entity/Entity;Ljava/util/List;Lnet/minecraft/core/Direction;)Z")
            },
            require = 2,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static boolean eris$bonemeal(
            boolean refused,
            @Local(argsOnly = true) UseOnContext context,
            @Local List<BlockSnapshot> snapshots) {
        return BoneMealSupport.placementRefused(refused, context, snapshots);
    }

    /**
     * Target: the returns of {@code CommonHooks#onPlaceItemIntoWorld}. Reason: ends the frame,
     * after NeoForge has written the placement's count over the held stack.
     */
    @ModifyReturnValue(
            method =
                    "onPlaceItemIntoWorld(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;",
            at = @At("RETURN"),
            require = 1)
    private static InteractionResult eris$exitPlacement(
            InteractionResult result, UseOnContext context) {
        PlacementFrames.pop(result, context);
        BoneMealSupport.endUse(context);
        return result;
    }
}
