// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import dev.brms.eris.mc1211.platform.HopperMixinSupport;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-039 section 4: the moves between game containers without an item handler, and the item
 * entities a hopper takes. No NeoForge event exists.
 */
@Mixin(value = HopperBlockEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class HopperBlockEntityMixin {

    @Shadow private int cooldownTime;

    /**
     * Target: the {@code canPlaceItemInContainer} of {@code tryMoveInItem}. Reason: {@code
     * InventoryMoveItemEvent} on the path without a handler (also the fallback after a refused
     * handler push). A null source is an item entity, which is the pickup event.
     */
    @ModifyExpressionValue(
            method = "tryMoveInItem",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;canPlaceItemInContainer(Lnet/minecraft/world/Container;Lnet/minecraft/world/item/ItemStack;ILnet/minecraft/core/Direction;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static boolean eris$move(
            boolean accepted,
            @Nullable @Local(argsOnly = true, ordinal = 0) Container source,
            @Local(argsOnly = true, ordinal = 1) Container destination,
            @Local(argsOnly = true) ItemStack stack,
            @Local(argsOnly = true) int slot,
            @Nullable @Local(argsOnly = true) Direction direction) {
        HopperMixinSupport.Move move = HopperMixinSupport.move();
        if (move == null || !accepted || source == null) {
            return accepted;
        }
        return !move.containerRefused(source, destination, stack, slot, direction);
    }

    /**
     * Target: the {@code getItemsAtAndAbove} of {@code suckInItems}. Reason: {@code
     * InventoryPickupItemEvent}, asked as the game reaches each entity.
     */
    @ModifyExpressionValue(
            method = "suckInItems",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;getItemsAtAndAbove(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/entity/Hopper;)Ljava/util/List;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static List<ItemEntity> eris$items(
            List<ItemEntity> found, @Local(argsOnly = true) Hopper hopper) {
        HopperMixinSupport.Pickup pickup = HopperMixinSupport.pickup();
        if (pickup == null || found.isEmpty()) {
            return found;
        }
        return pickup.asked(hopper, found);
    }

    /**
     * Target: the {@code intersects} of {@code entityInside}. Reason: remember the item that fell
     * in; it is asked about at the game's room test, after the hopper ejected.
     */
    @ModifyExpressionValue(
            method = "entityInside",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/phys/AABB;intersects(Lnet/minecraft/world/phys/AABB;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static boolean eris$fallingIn(
            boolean touches,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockState state,
            @Local(argsOnly = true) Entity entity,
            @Local(argsOnly = true) HopperBlockEntity hopper) {
        if (HopperMixinSupport.pickup() == null
                || !touches
                || FireMixinSupport.serverLevel(level) == null
                || !state.getValue(HopperBlock.ENABLED)
                || ((HopperBlockEntityMixin) (Object) hopper).cooldownTime > 0) {
            return touches;
        }
        HopperMixinSupport.falling(hopper, (ItemEntity) entity);
        return true;
    }

    /**
     * Target: the {@code inventoryFull} of {@code tryMoveItems}. Reason: the game pulls or takes
     * the fallen item only when this answers false, after ejecting. A refused item answers "full";
     * so does a hopper that a plugin removed while asked about the ejection, which would otherwise
     * take its own drop into the removed block.
     */
    @ModifyExpressionValue(
            method = "tryMoveItems",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;inventoryFull()Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static boolean eris$fallenItem(
            boolean full, @Local(argsOnly = true) HopperBlockEntity hopper) {
        HopperMixinSupport.Pickup pickup = HopperMixinSupport.pickup();
        if (pickup == null && HopperMixinSupport.move() == null) {
            return full;
        }
        ItemEntity item = HopperMixinSupport.takeFalling(hopper);
        if (hopper.isRemoved()) {
            return true;
        }
        if (pickup == null || item == null || full) {
            return full;
        }
        return pickup.pickupRefused(hopper, item);
    }
}
