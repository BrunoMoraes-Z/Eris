// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.CraftGridSupport;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Target: {@code TransientCraftingContainer}, the grid of the crafting table and of the player's
 * own screen. Reason: it carries the note that a plugin wrote into it (ADR-069 section 2), which
 * ends the moment the grid is empty: every method that can empty it is looked at, because the
 * player's own grid lives as long as he does and what he puts in later is his.
 */
@Mixin(value = TransientCraftingContainer.class, priority = 1000)
abstract class TransientCraftingContainerMixin implements CraftGridSupport.Grid {

    @Unique private boolean eris$written;

    @Inject(
            method = {"setItem", "clearContent"},
            at = @At("RETURN"),
            require = 2)
    private void eris$forgetAfterWrite(CallbackInfo ci) {
        eris$forgetWhenEmpty();
    }

    @Inject(
            method = {"removeItem", "removeItemNoUpdate"},
            at = @At("RETURN"),
            require = 2)
    private void eris$forgetAfterTake(CallbackInfoReturnable<ItemStack> cir) {
        eris$forgetWhenEmpty();
    }

    @Unique
    private void eris$forgetWhenEmpty() {
        if (eris$written && ((Container) this).isEmpty()) {
            eris$written = false;
        }
    }

    @Override
    public boolean eris$written() {
        return eris$written;
    }

    @Override
    public void eris$written(boolean written) {
        this.eris$written = written;
    }
}
