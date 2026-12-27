// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.RidingMixinSupport;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-062: a sneaking player a plugin kept on is ticked as a rider and asked again, as on Paper.
 */
@Mixin(value = Player.class, priority = ProtectionMixinPriority.VALUE)
abstract class PlayerRidingMixin extends LivingEntity {

    @Shadow public float bob;
    @Shadow public float oBob;

    private PlayerRidingMixin(EntityType<? extends LivingEntity> type, Level level) {
        super(type, level);
    }

    /**
     * Target: the {@code setShiftKeyDown(false)} after {@code stopRiding} in {@code rideTick},
     * before the return. Reason: Paper releases the key only for a player that got off, and goes on
     * to the rider's tick for one that did not. The rest of the method is repeated here, since an
     * injector cannot jump to it.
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
        if (RidingMixinSupport.dismount() == null
                || !player.isPassenger()
                || !RidingMixinSupport.refusedNow(player)) {
            return true;
        }
        super.rideTick();
        oBob = bob;
        bob = 0.0F;
        return false;
    }
}
