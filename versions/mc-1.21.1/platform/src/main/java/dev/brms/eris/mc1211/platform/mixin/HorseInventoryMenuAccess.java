// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.inventory.HorseInventoryMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Target: the {@code horse} field of {@code HorseInventoryMenu}. Reason: ADR-057 section 8, the top
 * container of the horse screen is the inventory view of that horse, not the bare container.
 */
@Mixin(value = HorseInventoryMenu.class, priority = HorseMixinPriority.VALUE)
public interface HorseInventoryMenuAccess {

    @Accessor("horse")
    AbstractHorse eris$horse();
}
