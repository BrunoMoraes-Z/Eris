// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.InventoryMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: the head of {@code AbstractContainerMenu#clicked}. Reason: NeoForge has no event for a
 * click in a container, and Bukkit's {@code InventoryClickEvent} must be able to veto it before the
 * game moves any item. With no handler (no plugins) or no plugin listening the injection returns at
 * once. A cancelled click is dropped and the container is resent to the player.
 */
@Mixin(value = AbstractContainerMenu.class, priority = 1000)
abstract class AbstractContainerMenuMixin {

    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true, require = 1)
    private void eris$click(int slot, int button, ClickType type, Player player, CallbackInfo ci) {
        InventoryMixinSupport.Handler handler = InventoryMixinSupport.handler();
        if (handler == null || !(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        AbstractContainerMenu self = (AbstractContainerMenu) (Object) this;
        if (handler.click(serverPlayer, self, slot, button, type)) {
            ci.cancel();
            self.sendAllDataToRemote();
        }
    }
}
