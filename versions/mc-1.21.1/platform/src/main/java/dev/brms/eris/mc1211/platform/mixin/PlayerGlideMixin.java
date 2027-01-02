// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.MobMovementMixinSupport;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 E2: {@code EntityToggleGlideEvent}, the sites of players. */
@Mixin(value = Player.class, priority = ProtectionMixinPriority.VALUE)
abstract class PlayerGlideMixin {

    private static final int FALL_FLYING = 7;

    /** Target: the flag write of {@code Player#travel}. Reason: flight ends gliding. */
    @WrapWithCondition(
            method = "travel",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/player/Player;setSharedFlag(IZ)V"),
            require = 1)
    private boolean eris$flying(Player self, int flag, boolean on) {
        MobMovementMixinSupport.Handler handler = MobMovementMixinSupport.glide();
        return handler == null
                || ((EntityAccess) self).eris$getSharedFlag(flag) == on
                || handler.glide(self, on);
    }

    /**
     * Target: {@code Player#startFallFlying}. Reason: gliding starts. As Paper, a refusal sets the
     * flag and clears it again, so that the client that already predicts the glide is corrected.
     */
    @WrapMethod(method = "startFallFlying", require = 1)
    private void eris$start(Operation<Void> original) {
        MobMovementMixinSupport.Handler handler = MobMovementMixinSupport.glide();
        EntityAccess self = (EntityAccess) this;
        boolean refused =
                handler != null
                        && !self.eris$getSharedFlag(FALL_FLYING)
                        && !handler.glide((Player) (Object) this, true);
        original.call();
        if (refused) {
            self.eris$setSharedFlag(FALL_FLYING, false);
        }
    }

    /**
     * Target: {@code Player#stopFallFlying}, called when a client could not start. Reason: it ends
     * a glide under way. Asked only then; a player who does not glide is only corrected, as the
     * game does.
     */
    @WrapMethod(method = "stopFallFlying", require = 1)
    private void eris$stop(Operation<Void> original) {
        MobMovementMixinSupport.Handler handler = MobMovementMixinSupport.glide();
        if (handler == null
                || !((EntityAccess) this).eris$getSharedFlag(FALL_FLYING)
                || handler.glide((Player) (Object) this, false)) {
            original.call();
        }
    }
}
