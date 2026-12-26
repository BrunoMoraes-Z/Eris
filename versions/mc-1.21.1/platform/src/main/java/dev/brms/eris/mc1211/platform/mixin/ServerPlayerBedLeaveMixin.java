// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.PlayerActionMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Target: {@code ServerPlayer#stopSleepInBed}, the one way a player leaves a bed (button, morning,
 * damage, teleport, disconnect). Reason (ADR-043 section 5): {@code PlayerBedLeaveEvent} can keep
 * the player asleep, which NeoForge's {@code PlayerWakeUpEvent} cannot. The whole method is wrapped
 * because it has three effects that must all be skipped together.
 */
@Mixin(value = ServerPlayer.class, priority = ProtectionMixinPriority.VALUE)
abstract class ServerPlayerBedLeaveMixin {

    @WrapMethod(method = "stopSleepInBed(ZZ)V", require = 1)
    private void eris$bedLeave(
            boolean wakeImmediately, boolean updateLevel, Operation<Void> original) {
        PlayerActionMixinSupport.Beds hook = PlayerActionMixinSupport.leave();
        if (hook != null
                && PlayerActionMixinSupport.stayInBed(hook, (ServerPlayer) (Object) this)) {
            return;
        }
        original.call(wakeImmediately, updateLevel);
    }
}
