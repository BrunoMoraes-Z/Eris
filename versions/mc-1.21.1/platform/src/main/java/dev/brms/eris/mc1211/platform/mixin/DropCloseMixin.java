// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.DropSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Target: {@code ServerPlayer#doCloseContainer}. Reason: a close run from a drop handler returns
 * the window's items while that window is still the player's; a cancelled drop among them must not
 * be put on a cursor that is about to be discarded.
 */
@Mixin(value = ServerPlayer.class, priority = 1100)
abstract class DropCloseMixin {

    @WrapMethod(method = "doCloseContainer")
    private void eris$noClickCursor(Operation<Void> original) {
        if (!DropSupport.active()) {
            original.call();
            return;
        }
        AbstractContainerMenu outer = DropSupport.swapClick(null);
        try {
            original.call();
        } finally {
            DropSupport.swapClick(outer);
        }
    }
}
