// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.MenuMixinSupport;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ItemCombinerMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: {@code ItemCombinerMenu#slotsChanged}, after it computed the result of an anvil or a
 * smithing table. Reason: {@code PrepareAnvilEvent} and {@code PrepareSmithingEvent} (ADR-070).
 */
@Mixin(ItemCombinerMenu.class)
abstract class ItemCombinerMenuMixin {

    /** Before the call, not at its head: a mod may cancel {@code createResult} there. */
    @Inject(
            method = "slotsChanged",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/inventory/ItemCombinerMenu;"
                                            + "createResult()V"),
            require = 1)
    private void eris$forgetVeto(Container container, CallbackInfo ci) {
        if (this instanceof MenuMixinSupport.MenuVeto veto) {
            veto.eris$resetVeto();
        }
    }

    @Inject(
            method = "slotsChanged",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/inventory/ItemCombinerMenu;createResult()V",
                            shift = At.Shift.AFTER),
            require = 1)
    private void eris$prepare(Container container, CallbackInfo ci) {
        MenuMixinSupport.changed((AbstractContainerMenu) (Object) this);
    }
}
