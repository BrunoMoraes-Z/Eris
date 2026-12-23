// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.HopperMixinSupport;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.Hopper;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.VanillaInventoryCodeHooks;
import org.apache.commons.lang3.tuple.Pair;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-039 section 4: the moves through item handlers, which is how NeoForge moves almost every item
 * of a hopper, dropper or crafter. No NeoForge event exists. Each hook changes a "yes" the game
 * already tests into the branch it has for a target that does not take the item.
 */
@Mixin(value = VanillaInventoryCodeHooks.class, priority = ProtectionMixinPriority.VALUE)
abstract class VanillaInventoryCodeHooksMixin {

    /**
     * Target: the {@code isEmpty} of the simulated insert in {@code insertStack} (the first of the
     * method). Reason: {@code InventoryMoveItemEvent} for a push, once the target accepted.
     */
    @ModifyExpressionValue(
            method = "insertStack",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/item/ItemStack;isEmpty()Z",
                            ordinal = 0),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static boolean eris$push(
            boolean accepted,
            @Local(argsOnly = true) BlockEntity source,
            @Local(argsOnly = true) Object destination,
            @Local(argsOnly = true) IItemHandler handler,
            @Local(argsOnly = true) ItemStack stack,
            @Local(argsOnly = true) int slot) {
        HopperMixinSupport.Move move = HopperMixinSupport.move();
        if (move == null || !accepted) {
            return accepted;
        }
        return !move.pushRefused(source, destination, handler, stack, slot);
    }

    /**
     * Target: the {@code canPlaceItem} of {@code extractHook}'s lambda. Reason: {@code
     * InventoryMoveItemEvent} for a pull. The game tests the slot's room after this call, so the
     * handler tests it too.
     */
    @ModifyExpressionValue(
            method = "lambda$extractHook$0",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/entity/Hopper;canPlaceItem(ILnet/minecraft/world/item/ItemStack;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static boolean eris$pull(
            boolean accepted,
            @Local(argsOnly = true) Hopper hopper,
            @Local(argsOnly = true) Pair<?, ?> from,
            @Local(ordinal = 0) int handlerSlot,
            @Local(ordinal = 1) int hopperSlot,
            @Local(ordinal = 0) ItemStack simulated) {
        HopperMixinSupport.Move move = HopperMixinSupport.move();
        if (move == null || !accepted) {
            return accepted;
        }
        return !move.pullRefused(
                hopper,
                from.getValue(),
                (IItemHandler) from.getKey(),
                handlerSlot,
                hopperSlot,
                simulated);
    }
}
