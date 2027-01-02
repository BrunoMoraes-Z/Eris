// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.StationMixinSupport;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.LoomMenu;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Target: {@code LoomMenu#clickMenuButton}. Reason: {@code
 * PlayerLoomPatternSelectEvent} (ADR-071 track I6), asked before the index is set.
 */
@Mixin(value = LoomMenu.class, priority = 1100)
abstract class LoomPickMixin {

    @WrapMethod(method = "clickMenuButton")
    private boolean eris$pick(Player player, int button, Operation<Boolean> original) {
        StationMixinSupport.PickHandler handler = StationMixinSupport.pick();
        if (handler == null) {
            return original.call(player, button);
        }
        int index = handler.pick(player, (AbstractContainerMenu) (Object) this, button);
        if (index == -1 && button != -1) {
            return false;
        }
        return original.call(player, index);
    }
}
