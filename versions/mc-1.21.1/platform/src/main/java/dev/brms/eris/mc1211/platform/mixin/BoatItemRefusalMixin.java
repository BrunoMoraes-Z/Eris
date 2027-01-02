// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Cancellable;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.ItemUseMixinSupport;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BoatItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Target: {@code addFreshEntity} in {@code BoatItem#use}. Reason: a refused boat stays in the hand
 * and the use answers {@code PASS}, as Paper does. Before that (ADR-071 I4) {@code
 * EntityPlaceEvent} is asked about the boat; refused, the use answers {@code FAIL}.
 */
@Mixin(value = BoatItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class BoatItemRefusalMixin {

    @WrapOperation(
            method = "use",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$refused(
            Level level,
            Entity entity,
            Operation<Boolean> original,
            @Local(argsOnly = true) Player player,
            @Local(argsOnly = true) InteractionHand hand,
            @Local HitResult hit,
            @Cancellable CallbackInfoReturnable<InteractionResultHolder<ItemStack>> ci) {
        ItemUseMixinSupport.Handler place = ItemUseMixinSupport.place(player);
        if (place != null
                && hit instanceof BlockHitResult block
                && !place.place(
                        (ServerPlayer) player,
                        hand,
                        entity,
                        block.getBlockPos(),
                        block.getDirection())) {
            ItemStack held = player.getItemInHand(hand);
            ci.setReturnValue(
                    ItemUseMixinSupport.left(player)
                            ? InteractionResultHolder.consume(held)
                            : InteractionResultHolder.fail(held));
            return false;
        }
        boolean added = original.call(level, entity);
        if (!added && PluginSpawnRefusal.refused(entity)) {
            PluginSpawnRefusal.resync(player);
            ci.setReturnValue(InteractionResultHolder.pass(player.getItemInHand(hand)));
        }
        return added;
    }
}
