// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Cancellable;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.ItemUseMixinSupport;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ArmorStandItem;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-071 I4: {@code EntityPlaceEvent} of an armor stand. Target: the {@code
 * addFreshEntityWithPassengers} of {@code ArmorStandItem#useOn}. Reason: asked before the stand
 * joins and the item is used.
 */
@Mixin(value = ArmorStandItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class ArmorStandItemPlaceMixin {

    @WrapOperation(
            method = "useOn",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;addFreshEntityWithPassengers(Lnet/minecraft/world/entity/Entity;)V"),
            require = 1)
    private void eris$place(
            ServerLevel level,
            Entity stand,
            Operation<Void> original,
            @Local(argsOnly = true) UseOnContext context,
            @Cancellable CallbackInfoReturnable<InteractionResult> ci) {
        ItemUseMixinSupport.Handler handler = ItemUseMixinSupport.place(context.getPlayer());
        if (handler != null
                && !handler.place(
                        (ServerPlayer) context.getPlayer(),
                        context.getHand(),
                        stand,
                        context.getClickedPos(),
                        context.getClickedFace())) {
            PluginSpawnRefusal.resync(context.getPlayer());
            ci.setReturnValue(
                    ItemUseMixinSupport.left(context.getPlayer())
                            ? InteractionResult.CONSUME
                            : InteractionResult.FAIL);
            return;
        }
        original.call(level, stand);
    }
}
