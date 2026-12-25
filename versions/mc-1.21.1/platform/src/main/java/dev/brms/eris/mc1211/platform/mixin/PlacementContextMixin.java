// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.PlacementFrames;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-039: tells the place hook which hand and stack a player's placement used, and lets plugins be
 * asked about a powder snow bucket while the player still holds it ({@link PlacementFrames}). The
 * injections change no value themselves; {@link PlacementFrames} puts back what listeners did to
 * the held stack, and only while a plugin listens to placements.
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
            @Local List<BlockSnapshot> snapshots) {
        PlacementFrames.push(context, snapshots);
        return face;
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
        return result;
    }
}
