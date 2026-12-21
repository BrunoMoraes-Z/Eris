// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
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
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-030 G2: {@code ServerPlayer#changeDimension}, the one method every cross-level move of a
 * player and every ender pearl ends in.
 *
 * <ul>
 *   <li>A {@code @WrapMethod} marks the player as "being decided" for the whole call, so the
 *       same-level {@code connection.teleport} inside {@code changeDimension} does not fire the G1
 *       gate a second time.
 *   <li>A {@code @WrapOperation} on {@code CommonHooks.onTravelToDimension}, the first statement of
 *       the method: it runs NeoForge's own {@code EntityTravelToDimensionEvent} first, and only
 *       when no mod cancelled it asks the plugin. A plugin cancel makes the call return false,
 *       which is exactly how NeoForge itself cancels (the method returns null), so every caller
 *       already handles it. A mod can neither un-cancel after the plugin, nor reach a plugin with a
 *       travel it cancelled.
 * </ul>
 */
@Mixin(value = ServerPlayer.class, priority = MoveMixinPriority.VALUE)
abstract class ServerPlayerMoveMixin {

    @Shadow public ServerGamePacketListenerImpl connection;

    @WrapMethod(
            method =
                    "changeDimension(Lnet/minecraft/world/level/portal/DimensionTransition;)Lnet/minecraft/world/entity/Entity;",
            require = 1)
    private Entity eris$gateDimension(DimensionTransition transition, Operation<Entity> original) {
        if (!PlatformHooks.TELEPORT.active() || !MoveSupport.enter((ServerPlayer) (Object) this)) {
            return original.call(transition);
        }
        try {
            return original.call(transition);
        } finally {
            MoveSupport.leave();
        }
    }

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
        boolean allowed = original.call(entity, dimension);
        ServerPlayer self = (ServerPlayer) (Object) this;
        if (!allowed || !MoveSupport.isDeciding(self)) {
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
}
