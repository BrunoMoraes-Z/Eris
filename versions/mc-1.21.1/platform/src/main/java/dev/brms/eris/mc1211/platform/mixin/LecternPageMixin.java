// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.HandItemMixinSupport;
import dev.brms.eris.mc1211.platform.LecternAt;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.LecternMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 I1: a page turned on a lectern's screen ({@code PlayerLecternPageChangeEvent}). */
@Mixin(value = LecternMenu.class, priority = ProtectionMixinPriority.VALUE)
abstract class LecternPageMixin {

    /**
     * Target: the {@code setData} of the previous and next buttons in {@code clickMenuButton} (the
     * second and third; the first is the jump to a page, which Paper does not report).
     */
    @WrapOperation(
            method = "clickMenuButton",
            at = {
                @At(
                        value = "INVOKE",
                        target = "Lnet/minecraft/world/inventory/LecternMenu;setData(II)V",
                        ordinal = 1),
                @At(
                        value = "INVOKE",
                        target = "Lnet/minecraft/world/inventory/LecternMenu;setData(II)V",
                        ordinal = 2)
            },
            require = 2)
    private void eris$page(
            LecternMenu menu,
            int id,
            int page,
            Operation<Void> original,
            @Local(argsOnly = true) Player player) {
        HandItemMixinSupport.Handler handler = HandItemMixinSupport.lecternPage();
        ServerPlayer asked = handler == null ? null : HandItemMixinSupport.asked(player);
        if (asked == null || !(menu instanceof LecternAt at) || at.eris$lectern() == null) {
            original.call(menu, id, page);
            return;
        }
        int chosen = handler.lecternPage(asked, menu, at.eris$lectern(), menu.getPage(), page);
        if (chosen >= 0) {
            original.call(menu, id, chosen);
        }
    }
}
