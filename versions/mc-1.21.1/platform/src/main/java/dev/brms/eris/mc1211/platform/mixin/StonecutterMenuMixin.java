// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.MenuMixinSupport;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.StonecutterMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Target: the end of {@code StonecutterMenu#slotsChanged} and the {@code setupResultSlot} call of
 * {@code clickMenuButton}. Reason: {@code PrepareResultEvent} (ADR-070), also when the player picks
 * a recipe, so that a plugin's refusal holds there too.
 */
@Mixin(StonecutterMenu.class)
abstract class StonecutterMenuMixin {

    @Inject(method = "slotsChanged", at = @At("RETURN"), require = 1)
    private void eris$prepare(Container container, CallbackInfo ci) {
        MenuMixinSupport.changed((AbstractContainerMenu) (Object) this);
    }

    @Inject(
            method = "clickMenuButton",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/inventory/StonecutterMenu;setupResultSlot()V",
                            shift = At.Shift.AFTER),
            require = 1)
    private void eris$prepareChoice(
            Player player, int button, CallbackInfoReturnable<Boolean> cir) {
        MenuMixinSupport.changed((AbstractContainerMenu) (Object) this);
    }
}
