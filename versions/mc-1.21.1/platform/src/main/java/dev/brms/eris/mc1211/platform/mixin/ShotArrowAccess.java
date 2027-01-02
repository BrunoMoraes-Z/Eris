// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Target: {@code AbstractArrow}. Reason: the stack a thrown trident gives back and hits with is
 * copied when it is made, before {@code PlayerLaunchProjectileEvent}; Paper copies it after.
 */
@Mixin(value = AbstractArrow.class, priority = ProtectionMixinPriority.VALUE)
public interface ShotArrowAccess {

    @Accessor("pickupItemStack")
    void eris$pickupStack(ItemStack stack);
}
