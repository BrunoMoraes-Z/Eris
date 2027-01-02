// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.KeptTrident;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code Inventory#add} in {@code ThrownTrident#tryPickup}, the return of Loyalty, which
 * does not look at the pickup rule. Reason: a thrown trident whose item the thrower kept ({@code
 * PlayerLaunchProjectileEvent}, ADR-071 track I3) must not give a second one. Only a trident marked
 * at such a throw is affected.
 */
@Mixin(value = ThrownTrident.class, priority = ProtectionMixinPriority.VALUE)
abstract class TridentKeptPickupMixin {

    @WrapOperation(
            method = "tryPickup(Lnet/minecraft/world/entity/player/Player;)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/player/Inventory;add(Lnet/minecraft/world/item/ItemStack;)Z"),
            require = 1)
    private boolean eris$kept(Inventory inventory, ItemStack stack, Operation<Boolean> original) {
        // Answering true removes the trident without giving anything.
        return KeptTrident.is((ThrownTrident) (Object) this) || original.call(inventory, stack);
    }
}
