// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.PickupMixinSupport;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-067: a returning trident has a second way into the inventory, used when the first one did not
 * take the stack. Without this hook a stack a plugin replaced, that does not fit, would be swapped
 * for the trident itself.
 */
@Mixin(value = ThrownTrident.class, priority = ProtectionMixinPriority.VALUE)
abstract class ThrownTridentPickupMixin {

    /** Target: {@code getPickupItem} in {@code tryPickup}. Reason: see the class comment. */
    @ModifyExpressionValue(
            method = "tryPickup(Lnet/minecraft/world/entity/player/Player;)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/projectile/ThrownTrident;getPickupItem()Lnet/minecraft/world/item/ItemStack;"),
            require = 1)
    private ItemStack eris$givenStack(ItemStack own) {
        ItemStack replacement = ((PickupMixinSupport.ArrowTouch) (Object) this).eris$replacement();
        return replacement == null ? own : replacement.copy();
    }
}
