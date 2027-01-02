// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Cancellable;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.ItemUseMixinSupport;
import dev.brms.eris.mc1211.platform.PluginSpawnRefusal;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.EndCrystalItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-071 I4: {@code EntityPlaceEvent} of an end crystal. Target: the {@code addFreshEntity} of
 * {@code EndCrystalItem#useOn}. Reason: asked before the crystal joins, the dragon fight looks for
 * it and the item is used.
 */
@Mixin(value = EndCrystalItem.class, priority = ProtectionMixinPriority.VALUE)
abstract class EndCrystalItemPlaceMixin {

    @WrapOperation(
            method = "useOn",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$place(
            Level level,
            Entity crystal,
            Operation<Boolean> original,
            @Local(argsOnly = true) UseOnContext context,
            @Cancellable CallbackInfoReturnable<InteractionResult> ci) {
        ItemUseMixinSupport.Handler handler = ItemUseMixinSupport.place(context.getPlayer());
        if (handler != null
                && !handler.place(
                        (ServerPlayer) context.getPlayer(),
                        context.getHand(),
                        crystal,
                        context.getClickedPos(),
                        context.getClickedFace())) {
            PluginSpawnRefusal.resync(context.getPlayer());
            ci.setReturnValue(
                    ItemUseMixinSupport.left(context.getPlayer())
                            ? InteractionResult.CONSUME
                            : InteractionResult.FAIL);
            return false;
        }
        return original.call(level, crystal);
    }
}
