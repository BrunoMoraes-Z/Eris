// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.TimeSkip;
import dev.brms.eris.mc1211.platform.WorldEventMixinSupport;
import net.minecraft.server.commands.TimeCommand;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-070 track W: {@code TimeSkipEvent} of {@code /time set} and {@code /time add}. The command
 * moves every level, so every level is asked about; a level that shares the overworld's time writes
 * nothing either way.
 */
@Mixin(value = TimeCommand.class, priority = ProtectionMixinPriority.VALUE)
abstract class TimeCommandMixin {

    /** Target: {@code setDayTime} in {@code setTime} and {@code addTime}. Reason: see the class. */
    @WrapOperation(
            method = {
                "setTime(Lnet/minecraft/commands/CommandSourceStack;I)I",
                "addTime(Lnet/minecraft/commands/CommandSourceStack;I)I"
            },
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/server/level/ServerLevel;setDayTime(J)V"),
            require = 2)
    private static void eris$commandSkip(ServerLevel level, long time, Operation<Void> original) {
        WorldEventMixinSupport.Handler handler = WorldEventMixinSupport.handler();
        if (handler == null) {
            original.call(level, time);
            return;
        }
        TimeSkip skip = handler.timeSkip(level, TimeSkip.Cause.COMMAND, time - level.getDayTime());
        if (skip == null) {
            original.call(level, time);
        } else if (!skip.cancelled()) {
            original.call(level, level.getDayTime() + skip.amount());
        }
    }
}
