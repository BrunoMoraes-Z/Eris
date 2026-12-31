// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.ExperienceMixinSupport;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** ADR-071 track X1: a window closed while its grindstone take is asked about. */
@Mixin(value = AbstractContainerMenu.class, priority = ProtectionMixinPriority.VALUE)
abstract class ExperienceGrindstoneMixin {

    /**
     * Target: the head of {@code clearContainer}. Reason: the take consumes these inputs, so a
     * close from {@code BlockExpEvent} must not give them back too. Runs when a window closes.
     */
    @Inject(method = "clearContainer", at = @At("HEAD"), cancellable = true, require = 1)
    private void eris$consumed(Player player, Container container, CallbackInfo ci) {
        if (ExperienceMixinSupport.isConsuming(container)) {
            ci.cancel();
        }
    }
}
