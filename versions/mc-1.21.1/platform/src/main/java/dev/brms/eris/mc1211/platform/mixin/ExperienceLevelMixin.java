// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.ExperienceMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 track X1: a level change, once a tick, where the game updates its own record. */
@Mixin(value = ServerPlayer.class, priority = ProtectionMixinPriority.VALUE)
abstract class ExperienceLevelMixin {

    @Shadow private int lastRecordedLevel;

    /**
     * Target: the write of {@code lastRecordedLevel} in {@code doTick}. Reason: {@code
     * PlayerLevelChangeEvent}; runs only on a tick where the level changed. The first record of a
     * player is no change.
     */
    @WrapOperation(
            method = "doTick",
            at =
                    @At(
                            value = "FIELD",
                            opcode = org.objectweb.asm.Opcodes.PUTFIELD,
                            target =
                                    "Lnet/minecraft/server/level/ServerPlayer;lastRecordedLevel:I"),
            require = 1)
    private void eris$level(ServerPlayer player, int level, Operation<Void> original) {
        int previous = lastRecordedLevel;
        original.call(player, level);
        ExperienceMixinSupport.Level handler = ExperienceMixinSupport.level();
        if (handler != null && previous != Integer.MIN_VALUE) {
            handler.changed(player, previous, level);
            // As Paper: a level set by the handler is not reported again.
            lastRecordedLevel = player.experienceLevel;
        }
    }
}
