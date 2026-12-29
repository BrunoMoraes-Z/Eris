// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.InventoryMixinSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: the head of {@code AbstractContainerMenu#clicked}. Reason: NeoForge has no event for a
 * click in a container, and Bukkit's {@code InventoryClickEvent} and {@code InventoryDragEvent}
 * must be able to veto it before the game moves any item. With no handler (no plugin listening) the
 * injection returns at once. A cancelled click is dropped and the container is resent to the
 * player; a drag is reported once, when it ends.
 *
 * <p>A handler that closes the window, or opens another one, ends the click too: the player's open
 * menu is compared before and after it (not with the clicked menu, so a menu a mod wraps keeps
 * working), because the game would go on to act on a menu whose items are already back with the
 * player. Paper 1.21.1 does the same for clicks in {@code
 * ServerGamePacketListenerImpl#handleContainerClick}; for drags it has no such check, and Eris
 * cancels them as well, which keeps every item. The menu the player now has is resent.
 *
 * <p>Order against other mods that inject at the head of the same method: the mixin priority is 1,
 * the lowest in use, so Mixin applies this one first; at one injection point the callbacks run in
 * application order and a cancelled callback returns before the next one, so a click Eris cancels
 * never reaches another mod's handler (checked by {@code InventoryMixinOrderGameTests}).
 */
@Mixin(value = AbstractContainerMenu.class, priority = 1)
abstract class AbstractContainerMenuMixin {

    @Shadow private int quickcraftType;

    @Shadow private int quickcraftStatus;

    @Shadow @Final private Set<Slot> quickcraftSlots;

    @Shadow
    protected abstract void resetQuickCraft();

    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true, require = 1)
    private void eris$click(int slot, int button, ClickType type, Player player, CallbackInfo ci) {
        // A tiny shell: it inlines, so the CallbackInfo never escapes.
        if (InventoryMixinSupport.handler() == null) {
            return;
        }
        // The slow path must not receive the CallbackInfo (it would escape on every call while a
        // handler is installed); it answers whether to cancel.
        if (eris$clickSlow(slot, button, type, player)) {
            ci.cancel();
        }
    }

    /** Returns true when the click must be cancelled. */
    private boolean eris$clickSlow(int slot, int button, ClickType type, Player player) {
        InventoryMixinSupport.Handler handler = InventoryMixinSupport.handler();
        if (handler == null || !(player instanceof ServerPlayer serverPlayer)) {
            return false;
        }
        AbstractContainerMenu self = (AbstractContainerMenu) (Object) this;
        AbstractContainerMenu open = serverPlayer.containerMenu;
        boolean cancelled;
        boolean replaced;
        if (type == ClickType.QUICK_CRAFT) {
            // Only the end of a drag (header 2) is reported, with the slots it touched.
            if (AbstractContainerMenu.getQuickcraftHeader(button) != 2
                    || quickcraftStatus != 1
                    || quickcraftSlots.isEmpty()) {
                return false;
            }
            cancelled =
                    handler.drag(
                            serverPlayer, self, new ArrayList<>(quickcraftSlots), quickcraftType);
            replaced = serverPlayer.containerMenu != open;
            if (cancelled || replaced) {
                resetQuickCraft();
            }
        } else {
            cancelled = handler.click(serverPlayer, self, slot, button, type);
            replaced = serverPlayer.containerMenu != open;
        }
        if (replaced) {
            // The client may have predicted the click into the window it no longer has.
            serverPlayer.containerMenu.sendAllDataToRemote();
        } else if (cancelled) {
            self.sendAllDataToRemote();
        }
        return cancelled || replaced;
    }

    @SuppressWarnings("unused")
    private static List<Slot> unused() {
        return List.of();
    }
}
