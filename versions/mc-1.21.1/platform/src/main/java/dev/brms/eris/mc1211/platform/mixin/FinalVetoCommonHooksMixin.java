// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.bridge.FinalVerdicts;
import dev.brms.eris.mc1211.platform.bridge.FinalVetoSupport;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.CommonHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-031: a plugin's cancel is final. Each handler wraps the {@code IEventBus.post(Event)} call
 * inside one NeoForge hook method of {@link CommonHooks}: it lets the post run, with every listener
 * of every priority, and only then re-applies the verdict the bridge recorded for that very event
 * instance, before the code that reads {@code isCanceled()}. With no verdict recorded the whole
 * cost is the read of {@code FinalVerdicts.pending}; the handlers are kept this small so the JIT
 * inlines them and the {@code Operation} does not escape.
 *
 * <p>Target and reason of each wrap: see the {@code method} lists; the rows are those of ADR-031
 * section 2. The handlers are static because the targets are.
 */
@Mixin(value = CommonHooks.class, priority = FinalVetoPriority.VALUE)
abstract class FinalVetoCommonHooksMixin {

    // Row 1: fireBlockBreak posts BreakEvent, then resends the block when it is cancelled.
    @WrapOperation(
            method = "fireBlockBreak",
            at = @At(value = "INVOKE", target = FinalVetoPriority.POST),
            require = 1)
    private static Event eris$finalBreak(IEventBus bus, Event event, Operation<Event> original) {
        Event result = original.call(bus, event);
        if (FinalVerdicts.pending != 0) {
            FinalVetoSupport.blockBreak(event);
        }
        return result;
    }

    // Row 2: handleBlockDrops posts BlockDropsEvent, then skips the drops when it is cancelled.
    @WrapOperation(
            method = "handleBlockDrops",
            at = @At(value = "INVOKE", target = FinalVetoPriority.POST),
            require = 1)
    private static Event eris$finalDrops(IEventBus bus, Event event, Operation<Event> original) {
        Event result = original.call(bus, event);
        if (FinalVerdicts.pending != 0) {
            FinalVetoSupport.blockDrops(event);
        }
        return result;
    }

    // Rows 7 and 11: chat returns null on cancel, LivingEntity#hurt returns false on cancel.
    @WrapOperation(
            method = {"onServerChatSubmittedEvent", "onEntityIncomingDamage"},
            at = @At(value = "INVOKE", target = FinalVetoPriority.POST),
            require = 2)
    private static Event eris$finalCancel(IEventBus bus, Event event, Operation<Event> original) {
        Event result = original.call(bus, event);
        if (FinalVerdicts.pending != 0) {
            FinalVetoSupport.cancel(event);
        }
        return result;
    }

    // Row 9: the three interactions with a block or an item read cancel, useBlock and useItem.
    @WrapOperation(
            method = {"onRightClickBlock", "onLeftClickBlock", "onItemRightClick"},
            at = @At(value = "INVOKE", target = FinalVetoPriority.POST),
            require = 3)
    private static Event eris$finalInteract(IEventBus bus, Event event, Operation<Event> original) {
        Event result = original.call(bus, event);
        if (FinalVerdicts.pending != 0) {
            FinalVetoSupport.interact(event);
        }
        return result;
    }

    // Row 10: the two interactions with an entity (only the Vec3 overload of the second posts).
    @WrapOperation(
            method = {
                "onInteractEntity",
                "onInteractEntityAt(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;"
            },
            at = @At(value = "INVOKE", target = FinalVetoPriority.POST),
            require = 2)
    private static Event eris$finalInteractEntity(
            IEventBus bus, Event event, Operation<Event> original) {
        Event result = original.call(bus, event);
        if (FinalVerdicts.pending != 0) {
            FinalVetoSupport.interactEntity(event);
        }
        return result;
    }

    // Row 17: onPlayerTossEvent returns null on cancel and the caller has already taken the stack.
    @WrapOperation(
            method = "onPlayerTossEvent",
            at = @At(value = "INVOKE", target = FinalVetoPriority.POST),
            require = 1)
    private static Event eris$finalToss(IEventBus bus, Event event, Operation<Event> original) {
        Event result = original.call(bus, event);
        if (FinalVerdicts.pending != 0) {
            FinalVetoSupport.toss(event);
        }
        return result;
    }
}
