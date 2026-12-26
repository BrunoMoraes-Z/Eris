// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.HorseTemperCarrier;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import net.minecraft.world.entity.animal.horse.Llama;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the return of {@code Llama#getMaxTemper}. Reason: it overrides {@code
 * AbstractHorse#getMaxTemper} without calling it, so the per-horse maximum of ADR-057 section 8
 * ({@code AbstractHorseMixin}) is applied here too.
 */
@Mixin(value = Llama.class, priority = HorseMixinPriority.VALUE)
abstract class LlamaMixin {

    @ModifyReturnValue(method = "getMaxTemper", at = @At("RETURN"), require = 1)
    private int eris$ownMaximum(int original) {
        int set = ((HorseTemperCarrier) this).eris$maxTemper();
        return set == 0 || !PlatformHooks.DOMESTICATION.active() ? original : set;
    }
}
