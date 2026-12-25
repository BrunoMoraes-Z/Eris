// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.LevelPvpOverride;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code ServerPlayer#isPvpAllowed}, which {@code canHarmPlayer} and {@code hurt} ask.
 * Reason: ADR-058 {@code World#setPVP} is per dimension, where Paper reads it. The level's field is
 * unset without plugins, and the game's answer goes through unchanged.
 */
@Mixin(value = ServerPlayer.class, priority = PvpMixinPriority.VALUE)
abstract class ServerPlayerPvpMixin {

    @ModifyReturnValue(method = "isPvpAllowed()Z", at = @At("RETURN"), require = 1)
    private boolean eris$levelPvp(boolean original) {
        Boolean override =
                ((LevelPvpOverride) ((ServerPlayer) (Object) this).serverLevel())
                        .eris$pvpOverride();
        return override == null ? original : override;
    }
}
