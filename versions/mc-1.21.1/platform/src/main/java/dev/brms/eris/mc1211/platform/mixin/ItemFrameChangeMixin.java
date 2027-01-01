// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.mc1211.platform.HandItemMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-071 I1: an item put in, turned or knocked out of a frame ({@code
 * PlayerItemFrameChangeEvent}).
 */
@Mixin(value = ItemFrame.class, priority = ProtectionMixinPriority.VALUE)
abstract class ItemFrameChangeMixin {

    /**
     * Target: the {@code setItem} of a placement in {@code interact}. Reason: nothing has moved and
     * the item is not yet used up; a refusal answers FAIL, as Paper does.
     */
    @Inject(
            method = "interact",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/decoration/ItemFrame;setItem(Lnet/minecraft/world/item/ItemStack;)V"),
            cancellable = true,
            require = 1)
    private void eris$place(
            Player player,
            InteractionHand hand,
            CallbackInfoReturnable<InteractionResult> callback,
            @Share("erisItem") LocalRef<ItemStack> chosen) {
        HandItemMixinSupport.Handler handler = HandItemMixinSupport.frame();
        ServerPlayer asked = handler == null ? null : HandItemMixinSupport.asked(player);
        if (asked == null) {
            return;
        }
        ItemStack held = player.getItemInHand(hand);
        ItemStack item = handler.framePlace(asked, (ItemFrame) (Object) this, held, hand);
        if (item == null) {
            callback.setReturnValue(InteractionResult.FAIL);
        } else if (item != held) {
            chosen.set(item);
        }
    }

    /**
     * Target: the same {@code setItem}. Reason: puts in the copy a plugin chose; the game still
     * uses up the stack in the hand.
     */
    @WrapOperation(
            method = "interact",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/decoration/ItemFrame;setItem(Lnet/minecraft/world/item/ItemStack;)V"),
            require = 1)
    private void eris$placedItem(
            ItemFrame frame,
            ItemStack held,
            Operation<Void> original,
            @Share("erisItem") LocalRef<ItemStack> chosen) {
        original.call(frame, chosen.get() == null ? held : chosen.get());
    }

    /**
     * Target: the {@code playSound} of a rotation in {@code interact}. Reason: the first effect of
     * turning the item.
     */
    @Inject(
            method = "interact",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/decoration/ItemFrame;playSound(Lnet/minecraft/sounds/SoundEvent;FF)V"),
            cancellable = true,
            require = 1)
    private void eris$rotate(
            Player player,
            InteractionHand hand,
            CallbackInfoReturnable<InteractionResult> callback) {
        HandItemMixinSupport.Handler handler = HandItemMixinSupport.frame();
        ServerPlayer asked = handler == null ? null : HandItemMixinSupport.asked(player);
        if (asked == null) {
            return;
        }
        ItemFrame self = (ItemFrame) (Object) this;
        ItemStack framed = self.getItem();
        ItemStack item = handler.frameRotate(asked, self);
        if (item == null) {
            callback.setReturnValue(InteractionResult.FAIL);
        } else if (item != framed) {
            self.setItem(item, false);
        }
    }

    /**
     * Target: the {@code dropItem} of a hit in {@code hurt}, after the damage hooks. Reason: where
     * Paper asks; a refusal answers true, as there, and keeps the item, the sound and the game
     * event.
     */
    @Inject(
            method = "hurt",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/decoration/ItemFrame;dropItem(Lnet/minecraft/world/entity/Entity;Z)V"),
            cancellable = true,
            require = 1)
    private void eris$remove(
            DamageSource source, float amount, CallbackInfoReturnable<Boolean> callback) {
        HandItemMixinSupport.Handler handler = HandItemMixinSupport.frame();
        ServerPlayer asked =
                handler != null && source.getEntity() instanceof Player player
                        ? HandItemMixinSupport.asked(player)
                        : null;
        if (asked == null) {
            return;
        }
        ItemFrame self = (ItemFrame) (Object) this;
        ItemStack framed = self.getItem();
        ItemStack item = handler.frameRemove(asked, self);
        if (item == null) {
            callback.setReturnValue(true);
        } else if (item != framed) {
            self.setItem(item, false);
        }
    }
}
