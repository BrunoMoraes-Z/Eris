// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.MoveSupport;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code connection.teleport(DDDFF)} that {@code PlayerList#placeNewPlayer} (join) and
 * {@code PlayerList#respawn} send. Reason (ADR-030 D3): both have their own plugin hooks, so the
 * teleport gate must not treat them as a mod teleport a plugin may veto. The wrapper only marks the
 * call exempt and runs it unchanged.
 */
@Mixin(value = PlayerList.class, priority = 1)
abstract class PlayerListMoveMixin {

    @WrapOperation(
            method = "placeNewPlayer",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;teleport(DDDFF)V"),
            require = 1)
    private void eris$joinTeleport(
            ServerGamePacketListenerImpl listener,
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            Operation<Void> original) {
        // The Operation stays in this shell: a slow path that is not inlined would make it escape.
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

    @WrapOperation(
            method = "respawn",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;teleport(DDDFF)V"),
            require = 1)
    private void eris$respawnTeleport(
            ServerGamePacketListenerImpl listener,
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            Operation<Void> original) {
        // The Operation stays in this shell: a slow path that is not inlined would make it escape.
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
