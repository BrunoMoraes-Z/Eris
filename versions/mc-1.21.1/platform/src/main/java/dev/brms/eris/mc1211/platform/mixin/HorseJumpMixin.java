// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.MobMovementMixinSupport;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import org.spongepowered.asm.mixin.Mixin;

/** ADR-071 E2: {@code HorseJumpEvent}. Camels override the method and, as on Paper, raise none. */
@Mixin(value = AbstractHorse.class, priority = ProtectionMixinPriority.VALUE)
abstract class HorseJumpMixin {

    /**
     * Target: {@code AbstractHorse#handleStartJump}. Reason: a refused jump neither rears nor
     * sounds.
     */
    @WrapMethod(method = "handleStartJump", require = 1)
    private void eris$jump(int strength, Operation<Void> original) {
        MobMovementMixinSupport.Handler handler = MobMovementMixinSupport.horseJump();
        if (handler == null || handler.horseJump((AbstractHorse) (Object) this, strength)) {
            original.call(strength);
        }
    }
}
