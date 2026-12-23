// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.HopperMixinSupport;
import java.util.List;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.MinecartHopper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-039 section 4: the hopper minecart's own search for items beside it. */
@Mixin(value = MinecartHopper.class, priority = ProtectionMixinPriority.VALUE)
abstract class MinecartHopperMixin {

    /**
     * Target: the {@code getEntitiesOfClass} of {@code MinecartHopper#suckInItems}. Reason: this
     * second loop would take an item the first one was refused.
     */
    @ModifyExpressionValue(
            method = "suckInItems",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private List<ItemEntity> eris$besideItems(List<ItemEntity> found) {
        HopperMixinSupport.Pickup pickup = HopperMixinSupport.pickup();
        if (pickup == null || found.isEmpty()) {
            return found;
        }
        return pickup.asked((MinecartHopper) (Object) this, found);
    }
}
