// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.PlayerMomentMixinSupport;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.PacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code onDisconnect} call of {@code Connection#handleDisconnection}, which runs once
 * per connection. Reason (ADR-071 B5): {@code PlayerConnectionCloseEvent}, after the quit, also for
 * a connection that closes during login or configuration.
 */
@Mixin(value = Connection.class, priority = ProtectionMixinPriority.VALUE)
abstract class ConnectionClosedMixin {

    @WrapOperation(
            method = "handleDisconnection()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/network/PacketListener;onDisconnect("
                                            + "Lnet/minecraft/network/DisconnectionDetails;)V"),
            require = 1)
    private void eris$closed(
            PacketListener listener, DisconnectionDetails details, Operation<Void> original) {
        original.call(listener, details);
        PlayerMomentMixinSupport.Handler hook = PlayerMomentMixinSupport.handler();
        if (hook != null) {
            hook.disconnected((Connection) (Object) this);
        }
    }
}
