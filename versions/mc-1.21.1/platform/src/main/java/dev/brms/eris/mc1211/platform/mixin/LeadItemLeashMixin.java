// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.mc1211.platform.LeashMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.LeadItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071: {@code PlayerLeashEntityEvent} for the entities a player ties to a fence, by a lead item
 * or by hand.
 */
@Mixin(value = LeadItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class LeadItemLeashMixin {

    /** Target: the bind of a lead item. Reason: it knows the hand, which the bind does not. */
    @WrapOperation(
            method = "useOn",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/LeadItem;bindPlayerMobs(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/InteractionResult;"),
            require = 1)
    private InteractionResult eris$hand(
            Player player,
            Level level,
            BlockPos pos,
            Operation<InteractionResult> original,
            @Local(argsOnly = true) UseOnContext context) {
        LeashMixinSupport.fenceOffHand(context.getHand() == InteractionHand.OFF_HAND);
        try {
            return original.call(player, level, pos);
        } finally {
            LeashMixinSupport.fenceOffHand(false);
        }
    }

    /**
     * Target: the knot of the bind. Reason: after every entity was refused, only a knot this bind
     * made may be removed; an older one may hold entities farther away.
     */
    @WrapOperation(
            method = "bindPlayerMobs",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/decoration/LeashFenceKnotEntity;getOrCreateKnot(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/entity/decoration/LeashFenceKnotEntity;"),
            require = 1)
    private static LeashFenceKnotEntity eris$knot(
            Level level,
            BlockPos pos,
            Operation<LeashFenceKnotEntity> original,
            @Share("made") LocalRef<LeashFenceKnotEntity> made) {
        boolean fresh =
                LeashMixinSupport.leash() != null
                        && level.getEntitiesOfClass(
                                        LeashFenceKnotEntity.class,
                                        new AABB(pos).inflate(1.0),
                                        knot -> knot.getPos().equals(pos))
                                .isEmpty();
        LeashFenceKnotEntity knot = original.call(level, pos);
        if (fresh) {
            made.set(knot);
        }
        return knot;
    }

    /** {@code asked}: 0 nobody, 1 only refusals, 2 at least one entity was tied. */
    @WrapOperation(
            method = "bindPlayerMobs",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Leashable;setLeashedTo(Lnet/minecraft/world/entity/Entity;Z)V"),
            require = 1)
    private static void eris$tie(
            Leashable leashable,
            Entity knot,
            boolean send,
            Operation<Void> original,
            @Local(argsOnly = true) Player player,
            @Share("asked") LocalIntRef asked) {
        LeashMixinSupport.Leash handler = LeashMixinSupport.leash();
        ServerPlayer real = handler == null ? null : LeashMixinSupport.real(player);
        if (real == null || !(leashable instanceof Entity entity)) {
            original.call(leashable, knot, send);
            return;
        }
        if (handler.leashes(entity, knot, real, LeashMixinSupport.fenceOffHand())
                && entity.isAlive()
                && knot.isAlive()
                && leashable.getLeashHolder() == player) {
            original.call(leashable, knot, send);
            asked.set(2);
            return;
        }
        LeashMixinSupport.resend(real, entity);
        if (asked.get() == 0) {
            asked.set(1);
        }
    }

    @WrapWithCondition(
            method = "bindPlayerMobs",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;gameEvent(Lnet/minecraft/core/Holder;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/gameevent/GameEvent$Context;)V"),
            require = 1)
    private static boolean eris$sound(
            Level level,
            Holder<GameEvent> event,
            BlockPos pos,
            GameEvent.Context context,
            @Share("asked") LocalIntRef asked) {
        return asked.get() != 1;
    }

    @ModifyReturnValue(method = "bindPlayerMobs", at = @At("RETURN"), require = 1)
    private static InteractionResult eris$refused(
            InteractionResult result,
            @Share("asked") LocalIntRef asked,
            @Share("made") LocalRef<LeashFenceKnotEntity> made) {
        if (asked.get() != 1) {
            return result;
        }
        LeashFenceKnotEntity knot = made.get();
        if (knot != null
                && LeadItem.leashableInArea(
                                knot.level(),
                                knot.getPos(),
                                leashable -> leashable.getLeashHolder() == knot)
                        .isEmpty()) {
            knot.discard();
        }
        return InteractionResult.PASS;
    }
}
