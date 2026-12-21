// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.bridge.FinalVerdicts;
import dev.brms.eris.mc1211.platform.bridge.FinalVetoSupport;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-031 row 4: {@code PersistentEntitySectionManager#addEntity} posts {@code
 * EntityJoinLevelEvent} inline (a NeoForge patch of this Minecraft class, not a hook method) and
 * returns false when it is cancelled. Players join through {@code ServerLevel#addPlayer}, which is
 * not bridged for cancel and is not wrapped. Hot (every chunk-loaded entity): see {@link
 * FinalVetoCommonHooksMixin}.
 */
@Mixin(value = PersistentEntitySectionManager.class, priority = FinalVetoPriority.VALUE)
abstract class FinalVetoEntitySectionMixin {

    @WrapOperation(
            method = "addEntity",
            at = @At(value = "INVOKE", target = FinalVetoPriority.POST),
            require = 1)
    private Event eris$finalSpawn(IEventBus bus, Event event, Operation<Event> original) {
        Event result = original.call(bus, event);
        if (FinalVerdicts.pending != 0) {
            FinalVetoSupport.cancel(event);
        }
        return result;
    }
}
