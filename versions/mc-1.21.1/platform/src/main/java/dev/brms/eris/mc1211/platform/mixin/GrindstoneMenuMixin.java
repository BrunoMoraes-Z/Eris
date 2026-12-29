// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.MenuMixinSupport;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: {@code GrindstoneMenu#slotsChanged} after the result, and the grindstone event call of
 * {@code createResult}. Reason: {@code PrepareGrindstoneEvent}, and to know that a mod cancelled
 * the grindstone (ADR-031, ADR-070).
 */
@Mixin(GrindstoneMenu.class)
abstract class GrindstoneMenuMixin implements MenuMixinSupport.MenuVeto {

    @Unique private boolean eris$vetoed;

    @Override
    public boolean eris$vetoed() {
        return eris$vetoed;
    }

    @Override
    public void eris$resetVeto() {
        eris$vetoed = false;
    }

    /** Before the call, not at its head: a mod may cancel {@code createResult} there. */
    @Inject(
            method = "slotsChanged",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/inventory/GrindstoneMenu;createResult()V"),
            require = 1)
    private void eris$forgetVeto(Container container, CallbackInfo ci) {
        eris$vetoed = false;
    }

    @Inject(
            method = "slotsChanged",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/inventory/GrindstoneMenu;createResult()V",
                            shift = At.Shift.AFTER),
            require = 1)
    private void eris$prepare(Container container, CallbackInfo ci) {
        MenuMixinSupport.changed((AbstractContainerMenu) (Object) this);
    }

    @WrapOperation(
            method = "createResult",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/common/CommonHooks;onGrindstoneChange("
                                            + "Lnet/minecraft/world/item/ItemStack;"
                                            + "Lnet/minecraft/world/item/ItemStack;"
                                            + "Lnet/minecraft/world/Container;I)I"),
            require = 1)
    private int eris$noteVeto(
            ItemStack top,
            ItemStack bottom,
            Container result,
            int xp,
            Operation<Integer> original) {
        int decided = original.call(top, bottom, result, xp);
        // MIN_VALUE lets the game compute; anything else with an empty result is a refusal.
        eris$vetoed = decided != Integer.MIN_VALUE && result.getItem(0).isEmpty();
        return decided;
    }
}
