// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.OrderProbe;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Test only (applied when {@code eris.test.mixinProbe} is set): another mod's head injection with
 * the default priority, to prove that a click Eris cancels never reaches it.
 */
@Mixin(value = AbstractContainerMenu.class, priority = 1000)
abstract class OrderProbeMenuMixin {

    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true, require = 1)
    private void probe$clicked(
            int slot, int button, ClickType type, Player player, CallbackInfo ci) {
        OrderProbe.MENU.incrementAndGet();
    }
}
