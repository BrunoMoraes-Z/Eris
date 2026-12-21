// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.bridge.FinalVerdicts;
import dev.brms.eris.mc1211.platform.bridge.FinalVetoSupport;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-031: the wraps of the hook methods of {@link EventHooks}; see {@link
 * FinalVetoCommonHooksMixin} for the mechanism and the cost.
 */
@Mixin(value = EventHooks.class, priority = FinalVetoPriority.VALUE)
abstract class FinalVetoEventHooksMixin {

    // Row 3: both place hooks return isCanceled() of the post; the caller restores the snapshots.
    @WrapOperation(
            method = {"onBlockPlace", "onMultiBlockPlace"},
            at = @At(value = "INVOKE", target = FinalVetoPriority.POST),
            require = 0)
    private static Event eris$finalPlace(IEventBus bus, Event event, Operation<Event> original) {
        Event result = original.call(bus, event);
        if (FinalVerdicts.pending != 0) {
            FinalVetoSupport.blockPlace(event);
        }
        return result;
    }

    // Rows 6 and 13: the five non-player teleport hooks (the callers read isCanceled() of the
    // returned event) and the piston hook (returns isCanceled(), the piston does not move).
    @WrapOperation(
            method = {
                "onEntityTeleportCommand",
                "onEntityTeleportSpreadPlayersCommand",
                "onEnderTeleport",
                "onEnderPearlLand",
                "onChorusFruitTeleport",
                "onPistonMovePre"
            },
            at = @At(value = "INVOKE", target = FinalVetoPriority.POST),
            require = 0)
    private static Event eris$finalCancel(IEventBus bus, Event event, Operation<Event> original) {
        Event result = original.call(bus, event);
        if (FinalVerdicts.pending != 0) {
            FinalVetoSupport.cancel(event);
        }
        return result;
    }

    // Row 12: onExplosionDetonate posts Detonate (not cancellable); the block list is the verdict.
    @WrapOperation(
            method = "onExplosionDetonate",
            at = @At(value = "INVOKE", target = FinalVetoPriority.POST),
            require = 0)
    private static Event eris$finalExplosion(
            IEventBus bus, Event event, Operation<Event> original) {
        Event result = original.call(bus, event);
        if (FinalVerdicts.pending != 0) {
            FinalVetoSupport.explosion(event);
        }
        return result;
    }

    // Row 18: fireItemPickupPre posts Pre; the caller reads canPickup() (hot: every item in range).
    @WrapOperation(
            method = "fireItemPickupPre",
            at = @At(value = "INVOKE", target = FinalVetoPriority.POST),
            require = 0)
    private static Event eris$finalPickup(IEventBus bus, Event event, Operation<Event> original) {
        Event result = original.call(bus, event);
        if (FinalVerdicts.pending != 0) {
            FinalVetoSupport.pickup(event);
        }
        return result;
    }
}
