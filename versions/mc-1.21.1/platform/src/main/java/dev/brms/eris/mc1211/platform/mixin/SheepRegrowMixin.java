// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.AnimalMixinSupport;
import net.minecraft.world.entity.animal.Sheep;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** ADR-071 track E1: wool growing back. */
@Mixin(value = Sheep.class, priority = ProtectionMixinPriority.VALUE)
abstract class SheepRegrowMixin {

    /**
     * Target: the head of {@code Sheep#ate}. Reason: {@code SheepRegrowWoolEvent}; a refusal gives
     * neither wool nor growth, as on Paper.
     */
    @Inject(method = "ate()V", at = @At("HEAD"), cancellable = true, require = 1)
    private void eris$regrow(CallbackInfo ci) {
        AnimalMixinSupport.Handler handler = AnimalMixinSupport.regrow();
        if (handler == null) {
            return;
        }
        Sheep self = (Sheep) (Object) this;
        if (AnimalMixinSupport.inWorld(self) && !handler.regrow(self)) {
            ci.cancel();
        }
    }
}
