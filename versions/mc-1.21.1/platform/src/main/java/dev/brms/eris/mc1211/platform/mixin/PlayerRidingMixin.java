// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.RidingMixinSupport;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-062: a refused exit of a sneaking player is asked again, as on Paper. */
@Mixin(value = Player.class, priority = ProtectionMixinPriority.VALUE)
abstract class PlayerRidingMixin {

    /**
     * Target: the {@code setShiftKeyDown(false)} after {@code stopRiding} in {@code rideTick}.
     * Reason: Paper releases the key only for a player that got off, so a refused exit is asked
     * again every tick while the player sneaks.
     */
    @WrapWithCondition(
            method = "rideTick()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/player/Player;setShiftKeyDown(Z)V"),
            require = 1)
    private boolean eris$keepSneaking(Player player, boolean down) {
        return RidingMixinSupport.dismount() == null || !player.isPassenger();
    }
}
