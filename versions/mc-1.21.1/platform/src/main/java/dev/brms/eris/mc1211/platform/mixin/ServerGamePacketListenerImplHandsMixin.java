// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.HandItemMixinSupport;
import java.util.List;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.living.LivingSwapItemsEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 I1: the packets of the swap key ({@code PlayerSwapHandItemsEvent}), of block picking
 * ({@code PlayerPickItemEvent}) and of a saved or signed book ({@code PlayerEditBookEvent}).
 */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = ProtectionMixinPriority.VALUE)
abstract class ServerGamePacketListenerImplHandsMixin {

    @Shadow public ServerPlayer player;

    /**
     * Target: NeoForge's {@code onLivingSwapHandItems} call in {@code handlePlayerAction}. Reason:
     * mods have had their say on the event, so the plugins are asked with what they left, and
     * nothing has moved yet.
     */
    @ModifyExpressionValue(
            method = "handlePlayerAction",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/common/CommonHooks;onLivingSwapHandItems(Lnet/minecraft/world/entity/LivingEntity;)Lnet/neoforged/neoforge/event/entity/living/LivingSwapItemsEvent$Hands;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private LivingSwapItemsEvent.Hands eris$swapHands(LivingSwapItemsEvent.Hands event) {
        HandItemMixinSupport.Handler handler = HandItemMixinSupport.swap();
        if (handler == null || event.isCanceled()) {
            return event;
        }
        ServerPlayer asked = HandItemMixinSupport.asked(player);
        if (asked != null) {
            handler.swapHands(asked, event);
        }
        return event;
    }

    /**
     * Target: {@code Inventory#pickSlot} in {@code handlePickItem}. Reason: the whole exchange; the
     * packets that follow it tell the client what really holds. An impossible slot is left to the
     * game.
     */
    @WrapOperation(
            method = "handlePickItem",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/player/Inventory;pickSlot(I)V"),
            require = 1)
    private void eris$pickItem(Inventory inventory, int source, Operation<Void> original) {
        HandItemMixinSupport.Handler handler = HandItemMixinSupport.pick();
        ServerPlayer asked = handler == null ? null : HandItemMixinSupport.asked(player);
        if (asked == null || source < 0 || source >= inventory.items.size()) {
            original.call(inventory, source);
            return;
        }
        int target = inventory.getSuitableHotbarSlot();
        HandItemMixinSupport.Pick pick = handler.pickItem(asked, source);
        if (pick == null) {
            return;
        }
        if (pick.target() == target && pick.source() == source) {
            original.call(inventory, source);
            return;
        }
        // The body of pickSlot, with the slots the plugin chose.
        inventory.selected = pick.target();
        ItemStack held = inventory.items.get(pick.target());
        inventory.items.set(pick.target(), inventory.items.get(pick.source()));
        inventory.items.set(pick.source(), held);
    }

    /**
     * Target: the {@code set} of the pages in {@code updateBookContents}. Reason: the only write of
     * a saved book, after the text filter.
     */
    @WrapOperation(
            method = "updateBookContents",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ItemStack;set(Lnet/minecraft/core/component/DataComponentType;Ljava/lang/Object;)Ljava/lang/Object;"),
            require = 1)
    private Object eris$saveBook(
            ItemStack book,
            DataComponentType<Object> type,
            Object pages,
            Operation<Object> original,
            @Local(argsOnly = true) int slot) {
        HandItemMixinSupport.Handler handler = HandItemMixinSupport.book();
        ServerPlayer asked = handler == null ? null : HandItemMixinSupport.asked(player);
        if (asked == null) {
            return original.call(book, type, pages);
        }
        ItemStack proposed = book.copy();
        proposed.set(type, pages);
        ItemStack result = handler.editBook(asked, slot, book, proposed, false);
        if (result == proposed) {
            return original.call(book, type, pages);
        }
        if (result != null && result != book) {
            asked.getInventory().setItem(slot, result);
        }
        return null;
    }

    /**
     * Target: the {@code Inventory#setItem} of {@code signBook}. Reason: the only write of a signed
     * book, after the text filter.
     */
    @WrapOperation(
            method = "signBook",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/player/Inventory;setItem(ILnet/minecraft/world/item/ItemStack;)V"),
            require = 1)
    private void eris$signBook(
            Inventory inventory, int slot, ItemStack written, Operation<Void> original) {
        HandItemMixinSupport.Handler handler = HandItemMixinSupport.book();
        ServerPlayer asked = handler == null ? null : HandItemMixinSupport.asked(player);
        if (asked == null) {
            original.call(inventory, slot, written);
            return;
        }
        ItemStack book = inventory.getItem(slot);
        ItemStack result = handler.editBook(asked, slot, book, written, true);
        if (result != null && result != book) {
            original.call(inventory, slot, result);
        }
    }
}
