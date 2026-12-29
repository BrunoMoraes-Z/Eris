// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.DropSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code drop} call of {@code handleSetCreativeModeSlot}. Reason: the creative client
 * makes that stack up, so when a plugin cancels the drop what does not fit the inventory is
 * discarded, as on Paper 1.21.1, instead of being left in the world.
 */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = 1100)
abstract class CreativeDropMixin {

    @WrapOperation(
            method = "handleSetCreativeModeSlot",
            at = @At(value = "INVOKE", target = DropTargets.SERVER_DROP),
            require = 1)
    private ItemEntity eris$conjured(
            ServerPlayer player,
            ItemStack stack,
            boolean includeName,
            Operation<ItemEntity> original) {
        if (!DropSupport.active()) {
            return original.call(player, stack, includeName);
        }
        ItemStack outer = DropSupport.swapConjured(stack);
        try {
            return original.call(player, stack, includeName);
        } finally {
            DropSupport.swapConjured(outer);
        }
    }
}
