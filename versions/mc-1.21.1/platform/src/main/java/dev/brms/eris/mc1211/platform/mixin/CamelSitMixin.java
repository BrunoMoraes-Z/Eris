// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.AnimalMixinSupport;
import net.minecraft.world.entity.animal.camel.Camel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** ADR-071 track E1: a camel sitting down and getting up, asked only on a change. */
@Mixin(value = Camel.class, priority = ProtectionMixinPriority.VALUE)
abstract class CamelSitMixin {

    @Shadow
    public abstract boolean isCamelSitting();

    /** Target: {@code Camel#sitDown}. Reason: {@code EntityToggleSitEvent}. */
    @Inject(method = "sitDown()V", at = @At("HEAD"), cancellable = true, require = 1)
    private void eris$sitDown(CallbackInfo ci) {
        if (eris$refused(false, true)) {
            ci.cancel();
        }
    }

    /** Target: {@code Camel#standUp}. Reason: {@code EntityToggleSitEvent}. */
    @Inject(method = "standUp()V", at = @At("HEAD"), cancellable = true, require = 1)
    private void eris$standUp(CallbackInfo ci) {
        if (eris$refused(true, false)) {
            ci.cancel();
        }
    }

    /**
     * Target: {@code Camel#standUpInstantly}. Reason: {@code EntityToggleSitEvent} when it sits; a
     * standing camel takes the game's path without a question.
     */
    @Inject(method = "standUpInstantly()V", at = @At("HEAD"), cancellable = true, require = 1)
    private void eris$standUpInstantly(CallbackInfo ci) {
        if (eris$refused(true, false)) {
            ci.cancel();
        }
    }

    @org.spongepowered.asm.mixin.Unique
    private boolean eris$refused(boolean wasSitting, boolean sitting) {
        AnimalMixinSupport.Handler handler = AnimalMixinSupport.sit();
        if (handler == null || isCamelSitting() != wasSitting) {
            return false;
        }
        Camel self = (Camel) (Object) this;
        return AnimalMixinSupport.inWorld(self) && !handler.sit(self, sitting);
    }
}
