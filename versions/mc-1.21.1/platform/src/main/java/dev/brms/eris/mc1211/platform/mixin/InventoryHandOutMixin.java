// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.ModBreakSupport;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: {@code Inventory#placeItemBackInInventory(ItemStack, boolean)}. Reason (ADR-067):
 * wrenches of Create and Applied Energistics 2 hand their drops out through it. When a plugin
 * switched the drops of that take-down off, the mod still does its own removal, of a part or of the
 * whole block, and only the hand-out is discarded. Without a plugin nothing is ever silenced.
 */
@Mixin(value = Inventory.class, priority = ProtectionMixinPriority.VALUE)
abstract class InventoryHandOutMixin {

    @Shadow @Final public Player player;

    @Inject(
            method = "placeItemBackInInventory(Lnet/minecraft/world/item/ItemStack;Z)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void eris$discardSwitchedOffDrop(ItemStack stack, boolean sendPacket, CallbackInfo ci) {
        if (ModBreakSupport.isSilenced(player)) {
            ci.cancel();
        }
    }
}
