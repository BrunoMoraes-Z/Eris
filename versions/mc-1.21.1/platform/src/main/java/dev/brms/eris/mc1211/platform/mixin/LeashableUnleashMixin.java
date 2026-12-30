// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.bridge.EntityUnleash;
import dev.brms.eris.mc1211.platform.LeashMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Leashable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071: {@code EntityUnleashEvent} where the game takes a lead off without a player. */
@Mixin(value = Leashable.class, priority = ProtectionMixinPriority.VALUE)
public interface LeashableUnleashMixin {

    /**
     * Target: the drop of a leash whose holder, or whose entity, is gone. Paper cannot refuse it;
     * only the dropped item can be changed.
     */
    @WrapOperation(
            method = "tickLeash",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Leashable;dropLeash(Lnet/minecraft/world/entity/Entity;ZZ)V"),
            require = 1)
    private static void eris$gone(
            Entity entity, boolean send, boolean drop, Operation<Void> original) {
        LeashMixinSupport.Unleash handler = LeashMixinSupport.unleash();
        if (handler == null || !LeashMixinSupport.onServer(entity)) {
            original.call(entity, send, drop);
            return;
        }
        LeashMixinSupport.Outcome outcome =
                handler.unleash(
                        entity,
                        entity.isAlive()
                                ? EntityUnleash.Reason.HOLDER_GONE
                                : EntityUnleash.Reason.PLAYER_UNLEASH,
                        null,
                        false,
                        drop);
        original.call(entity, send, outcome == LeashMixinSupport.Outcome.DROP);
    }

    /** Target: the drop of a leash stretched too far. */
    @WrapOperation(
            method = "leashTooFarBehaviour",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/Leashable;dropLeash(ZZ)V"),
            require = 1)
    private void eris$tooFar(
            Leashable leashable, boolean send, boolean drop, Operation<Void> original) {
        LeashMixinSupport.Unleash handler = LeashMixinSupport.unleash();
        if (handler == null
                || !(leashable instanceof Entity entity)
                || !LeashMixinSupport.onServer(entity)) {
            original.call(leashable, send, drop);
            return;
        }
        LeashMixinSupport.Outcome outcome =
                handler.unleash(entity, EntityUnleash.Reason.DISTANCE, null, false, drop);
        if (outcome != LeashMixinSupport.Outcome.REFUSED) {
            original.call(leashable, send, outcome == LeashMixinSupport.Outcome.DROP);
        }
    }
}
