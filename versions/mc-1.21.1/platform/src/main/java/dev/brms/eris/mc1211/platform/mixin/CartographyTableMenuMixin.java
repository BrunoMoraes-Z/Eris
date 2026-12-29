// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.MenuMixinSupport;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CartographyTableMenu;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: {@code CartographyTableMenu#slotsChanged}. Reason: {@code PrepareResultEvent} (ADR-070).
 * The game also calls it when the result container changes and computes its result again, which
 * would undo what a plugin set or refused; while a plugin listens that call is skipped, as Paper
 * removed it.
 */
@Mixin(CartographyTableMenu.class)
abstract class CartographyTableMenuMixin {

    @Shadow @Final public Container container;

    @Inject(method = "slotsChanged", at = @At("HEAD"), cancellable = true, require = 1)
    private void eris$keepResult(Container changed, CallbackInfo ci) {
        if (changed != container
                && MenuMixinSupport.keepsResult((AbstractContainerMenu) (Object) this)) {
            ci.cancel();
        }
    }

    @Inject(method = "slotsChanged", at = @At("RETURN"), require = 1)
    private void eris$prepare(Container changed, CallbackInfo ci) {
        if (changed == container) {
            MenuMixinSupport.changed((AbstractContainerMenu) (Object) this);
        }
    }
}
