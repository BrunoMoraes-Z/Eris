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
import net.minecraft.world.item.MinecartItem;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Target: {@code addFreshEntity} in {@code MinecartItem#useOn}. Reason: a refused cart stays in the
 * hand and the use answers {@code PASS}, as Paper does. Before that (ADR-071 I4) {@code
 * EntityPlaceEvent} is asked about the cart; refused, the use answers {@code FAIL}.
 */
@Mixin(value = MinecartItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class MinecartItemRefusalMixin {

    @WrapOperation(
            method = "useOn",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$refused(
            ServerLevel level,
            Entity entity,
            Operation<Boolean> original,
            @Local(argsOnly = true) UseOnContext context,
            @Cancellable CallbackInfoReturnable<InteractionResult> ci) {
        ItemUseMixinSupport.Handler place = ItemUseMixinSupport.place(context.getPlayer());
        if (place != null
                && !place.place(
                        (ServerPlayer) context.getPlayer(),
                        context.getHand(),
                        entity,
                        context.getClickedPos(),
                        context.getClickedFace())) {
            PluginSpawnRefusal.resync(context.getPlayer());
            ci.setReturnValue(
                    ItemUseMixinSupport.left(context.getPlayer())
                            ? InteractionResult.CONSUME
                            : InteractionResult.FAIL);
            return false;
        }
        boolean added = original.call(level, entity);
        if (!added && PluginSpawnRefusal.refused(entity)) {
            PluginSpawnRefusal.resync(context.getPlayer());
            ci.setReturnValue(InteractionResult.PASS);
        }
        return added;
    }
}
