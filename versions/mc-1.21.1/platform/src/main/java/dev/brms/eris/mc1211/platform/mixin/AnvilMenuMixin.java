// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.MenuMixinSupport;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Target: {@code AnvilMenu#setItemName} after it computed the result, and the {@code
 * AnvilUpdateEvent} call of {@code createResult}. Reason: {@code PrepareAnvilEvent} on a rename,
 * and to know that a mod cancelled the anvil (ADR-031, ADR-070).
 */
@Mixin(AnvilMenu.class)
abstract class AnvilMenuMixin implements MenuMixinSupport.MenuVeto {

    @Unique private boolean eris$vetoed;

    @Override
    public boolean eris$vetoed() {
        return eris$vetoed;
    }

    @Inject(
            method = "setItemName",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/inventory/AnvilMenu;createResult()V",
                            shift = At.Shift.AFTER),
            require = 1)
    private void eris$prepare(String name, CallbackInfoReturnable<Boolean> cir) {
        MenuMixinSupport.changed((AbstractContainerMenu) (Object) this);
    }

    @Override
    public void eris$resetVeto() {
        eris$vetoed = false;
    }

    /** Before the call, not at its head: a mod may cancel {@code createResult} there. */
    @Inject(
            method = "setItemName",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/inventory/AnvilMenu;createResult()V"),
            require = 1)
    private void eris$forgetVeto(String name, CallbackInfoReturnable<Boolean> cir) {
        eris$vetoed = false;
    }

    @WrapOperation(
            method = "createResult",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/common/CommonHooks;onAnvilChange("
                                            + "Lnet/minecraft/world/inventory/AnvilMenu;"
                                            + "Lnet/minecraft/world/item/ItemStack;"
                                            + "Lnet/minecraft/world/item/ItemStack;"
                                            + "Lnet/minecraft/world/Container;"
                                            + "Ljava/lang/String;J"
                                            + "Lnet/minecraft/world/entity/player/Player;)Z"),
            require = 1)
    private boolean eris$noteVeto(
            AnvilMenu menu,
            ItemStack left,
            ItemStack right,
            Container result,
            String name,
            long cost,
            Player player,
            Operation<Boolean> original) {
        boolean goOn = original.call(menu, left, right, result, name, cost, player);
        // False with a result is a mod's own output, which plugins are asked about.
        eris$vetoed = !goOn && result.getItem(0).isEmpty();
        return goOn;
    }
}
