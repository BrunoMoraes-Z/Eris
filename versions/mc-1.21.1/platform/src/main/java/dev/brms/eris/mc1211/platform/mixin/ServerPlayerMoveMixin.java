// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.MoveSupport;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-030 G2: {@code ServerPlayer#changeDimension}, the one method every cross-level move of a
 * player and every ender pearl ends in.
 *
 * <ul>
 *   <li>A {@code @WrapOperation} on {@code CommonHooks.onTravelToDimension}, the first statement of
 *       the method: it runs NeoForge's own {@code EntityTravelToDimensionEvent} first, and only
 *       when no mod cancelled it asks the plugin. A plugin cancel makes the call return false,
 *       which is exactly how NeoForge itself cancels (the method returns null), so every caller
 *       already handles it. A mod can neither un-cancel after the plugin, nor reach a plugin with a
 *       travel it cancelled.
 *   <li>A {@code @WrapOperation} on the two {@code connection.teleport(DDDFF)} calls of the body,
 *       which mark exactly those calls exempt: the move was just decided, so the same-level
 *       teleport inside {@code changeDimension} must not fire the G1 gate a second time. A teleport
 *       a mod raises elsewhere in the method (a {@code PlayerChangedDimensionEvent} listener, a
 *       post-transition callback) is still gated.
 * </ul>
 */
@Mixin(value = ServerPlayer.class, priority = MoveMixinPriority.VALUE)
abstract class ServerPlayerMoveMixin {

    @WrapOperation(
            method = "changeDimension",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/common/CommonHooks;onTravelToDimension(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/resources/ResourceKey;)Z"),
            require = 1)
    private boolean eris$decideDimension(
            Entity entity,
            ResourceKey<Level> dimension,
            Operation<Boolean> original,
            @Local(argsOnly = true) DimensionTransition transition) {
        if (!PlatformHooks.TELEPORT.active()) {
            return original.call(entity, dimension);
        }
        boolean allowed = original.call(entity, dimension);
        ServerPlayer self = (ServerPlayer) (Object) this;
        if (!allowed || MoveSupport.skip(self)) {
            return allowed;
        }
        MoveSupport.Handler handler = MoveSupport.handler();
        if (handler == null) {
            return true;
        }
        MoveSupport.Verdict verdict = handler.dimension(self, transition);
        switch (verdict.kind()) {
            case VETO -> {
                handler.vetoed(self, "changeDimension");
                MoveSupport.resync(self);
                return false;
            }
            case CHANGED -> {
                MoveSupport.relocate(self, verdict);
                return false;
            }
            case HANDLED -> {
                return false;
            }
            default -> {
                return true;
            }
        }
    }

    @WrapOperation(
            method = "changeDimension",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;teleport(DDDFF)V"),
            require = 2)
    private void eris$decidedTeleport(
            ServerGamePacketListenerImpl listener,
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            Operation<Void> original) {
        if (!PlatformHooks.TELEPORT.active()) {
            original.call(listener, x, y, z, yaw, pitch);
            return;
        }
        boolean begun = MoveSupport.beginExempt(listener.getPlayer());
        try {
            original.call(listener, x, y, z, yaw, pitch);
        } finally {
            MoveSupport.endExempt(begun);
        }
    }
}
