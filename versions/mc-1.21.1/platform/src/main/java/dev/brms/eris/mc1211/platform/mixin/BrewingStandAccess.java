// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Target: the {@code fuel} field of {@code BrewingStandBlockEntity}. Reason: the fuel level of
 * {@code BrewEvent}; the only other reader is a protected field. An accessor changes no behaviour.
 */
@Mixin(value = BrewingStandBlockEntity.class, priority = 1000)
public interface BrewingStandAccess {

    @Accessor("fuel")
    int eris$fuel();
}
