// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dev.brms.eris.bridge.EntityUnleash;
import dev.brms.eris.mc1211.platform.LeashMixinSupport;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.LeadItem;
import net.minecraft.world.level.gameevent.GameEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071: a click on a leash knot, which ties the player's entities to it ({@code
 * PlayerLeashEntityEvent}) or takes the knot's entities off ({@code PlayerUnleashEntityEvent}).
 */
@Mixin(value = LeashFenceKnotEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class LeashKnotLeashMixin {

    @WrapOperation(
            method = "interact",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Leashable;setLeashedTo(Lnet/minecraft/world/entity/Entity;Z)V"),
            require = 1)
    private void eris$tie(
            Leashable leashable,
            Entity knot,
            boolean send,
            Operation<Void> original,
            @Local(argsOnly = true) Player player,
            @Local(argsOnly = true) InteractionHand hand) {
        LeashMixinSupport.Leash handler = LeashMixinSupport.leash();
        ServerPlayer real = handler == null ? null : LeashMixinSupport.real(player);
        if (real == null || !(leashable instanceof Entity entity)) {
            original.call(leashable, knot, send);
            return;
        }
        if (handler.leashes(entity, knot, real, hand == InteractionHand.OFF_HAND)
                && entity.isAlive()
                && knot.isAlive()
                && leashable.getLeashHolder() == player) {
            original.call(leashable, knot, send);
        } else {
            LeashMixinSupport.resend(real, entity);
        }
    }

    /**
     * Target: the removal of the knot on a click. Reason: the game removes it first and the leads
     * fall off a tick later, with nobody to ask. While a plugin listens, each entity is asked about
     * and let go here, as Paper does, and a knot that still holds a refused one stays.
     */
    @WrapOperation(
            method = "interact",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/decoration/LeashFenceKnotEntity;discard()V"),
            require = 1)
    private void eris$untie(
            LeashFenceKnotEntity knot,
            Operation<Void> original,
            @Local(argsOnly = true) Player player,
            @Local(argsOnly = true) InteractionHand hand,
            @Share("untied") LocalBooleanRef untied) {
        LeashMixinSupport.Unleash handler = LeashMixinSupport.unleash();
        ServerPlayer real = handler == null ? null : LeashMixinSupport.real(player);
        if (real == null) {
            original.call(knot);
            return;
        }
        untied.set(true);
        List<Leashable> held =
                LeadItem.leashableInArea(
                        knot.level(),
                        knot.getPos(),
                        leashable -> leashable.getLeashHolder() == knot);
        boolean remove = true;
        boolean dropped = false;
        for (Leashable leashable : held) {
            // An earlier handler may have moved or freed this one.
            if (!(leashable instanceof Entity entity) || leashable.getLeashHolder() != knot) {
                continue;
            }
            LeashMixinSupport.Outcome outcome =
                    handler.unleash(
                            entity,
                            EntityUnleash.Reason.PLAYER_UNLEASH,
                            real,
                            hand == InteractionHand.OFF_HAND,
                            !player.hasInfiniteMaterials());
            if (outcome == LeashMixinSupport.Outcome.REFUSED) {
                remove = false;
                LeashMixinSupport.resend(real, entity);
            } else if (leashable.getLeashHolder() == knot) {
                leashable.dropLeash(true, outcome == LeashMixinSupport.Outcome.DROP);
                dropped = true;
            }
        }
        if (remove) {
            original.call(knot);
        }
        if (dropped) {
            knot.gameEvent(GameEvent.BLOCK_ATTACH, player);
        }
    }

    /**
     * Target: the creative test after the removal. Reason: the loop behind it takes the lead off
     * whatever still holds on, which would be exactly the refused entities.
     */
    @ModifyExpressionValue(
            method = "interact",
            at =
                    @At(
                            value = "FIELD",
                            target = "Lnet/minecraft/world/entity/player/Abilities;instabuild:Z"),
            require = 1)
    private boolean eris$creative(boolean instabuild, @Share("untied") LocalBooleanRef untied) {
        return instabuild && !untied.get();
    }
}
