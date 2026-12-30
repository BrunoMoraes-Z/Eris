// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import dev.brms.eris.bridge.EntityUnleash;
import dev.brms.eris.mc1211.platform.LeashMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-071: {@code PlayerUnleashEntityEvent} and {@code PlayerLeashEntityEvent} for a click on an
 * entity. Both ask before the lead or the item moves.
 */
@Mixin(value = Entity.class, priority = ProtectionMixinPriority.VALUE)
abstract class EntityLeashMixin {

    /** Target: before the holder's click takes the lead off. 1 drops the item, 2 does not. */
    @Inject(
            method = "interact",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/Leashable;dropLeash(ZZ)V"),
            cancellable = true,
            require = 1)
    private void eris$unleash(
            Player player,
            InteractionHand hand,
            CallbackInfoReturnable<InteractionResult> cir,
            @Share("drop") LocalIntRef drop) {
        LeashMixinSupport.Unleash handler = LeashMixinSupport.unleash();
        ServerPlayer real = handler == null ? null : LeashMixinSupport.real(player);
        if (real == null) {
            return;
        }
        Entity self = (Entity) (Object) this;
        LeashMixinSupport.Outcome outcome =
                handler.unleash(
                        self,
                        EntityUnleash.Reason.PLAYER_UNLEASH,
                        real,
                        hand == InteractionHand.OFF_HAND,
                        !player.hasInfiniteMaterials());
        if (outcome == LeashMixinSupport.Outcome.REFUSED) {
            LeashMixinSupport.resend(real, self);
            cir.setReturnValue(InteractionResult.PASS);
            return;
        }
        drop.set(outcome == LeashMixinSupport.Outcome.DROP ? 1 : 2);
    }

    @WrapOperation(
            method = "interact",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/Leashable;dropLeash(ZZ)V"),
            require = 1)
    private void eris$drop(
            Leashable leashable,
            boolean send,
            boolean dropItem,
            Operation<Void> original,
            @Share("drop") LocalIntRef drop) {
        original.call(leashable, send, drop.get() == 0 ? dropItem : drop.get() == 1);
    }

    /**
     * Target: before a lead item ties the entity to the player. Reason: after the handler, the hand
     * must still hold the lead the game took, or a plugin that replaced the stack would get an
     * entity on a lead for nothing.
     */
    @Inject(
            method = "interact",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Leashable;setLeashedTo(Lnet/minecraft/world/entity/Entity;Z)V"),
            cancellable = true,
            require = 1)
    private void eris$leash(
            Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        LeashMixinSupport.Leash handler = LeashMixinSupport.leash();
        ServerPlayer real = handler == null ? null : LeashMixinSupport.real(player);
        if (real == null) {
            return;
        }
        Entity self = (Entity) (Object) this;
        ItemStack held = player.getItemInHand(hand);
        boolean allowed =
                handler.leashes(self, player, real, hand == InteractionHand.OFF_HAND)
                        // A handler may kick: the lead would hang on a player who left.
                        && !real.hasDisconnected()
                        && self.isAlive()
                        && ((Leashable) self).canHaveALeashAttachedToIt()
                        && player.getItemInHand(hand) == held
                        && held.is(Items.LEAD);
        if (!allowed) {
            LeashMixinSupport.resend(real, self);
            real.containerMenu.sendAllDataToRemote();
            cir.setReturnValue(InteractionResult.PASS);
        }
    }
}
