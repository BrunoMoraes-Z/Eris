// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.InputMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the sneak flag write of {@code ServerPlayer#setPlayerInput}, the input packet of a
 * passenger, which arrives every tick. As Paper, only a change is asked, and a refusal keeps the
 * flag (and the rider mounted); the steering input was written already.
 */
@Mixin(value = ServerPlayer.class, priority = ProtectionMixinPriority.VALUE)
abstract class ServerPlayerInputMixin {

    @WrapWithCondition(
            method = "setPlayerInput",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerPlayer;setShiftKeyDown(Z)V"),
            require = 1)
    private boolean eris$riderSneak(ServerPlayer rider, boolean sneaking) {
        InputMixinSupport.Toggles handler = InputMixinSupport.toggles();
        return handler == null
                || rider instanceof FakePlayer
                || rider.isShiftKeyDown() == sneaking
                || !handler.riderSneak(rider, sneaking);
    }
}
