// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.compat;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.ModBreakSupport;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Target: {@code WrenchEventHandler#useOwnWrenchLogicForCreateBlocks} of Create, where another
 * mod's wrench takes a Create block down. Reason (ADR-067): the {@code BreakEvent} posted inside it
 * is a take-down by wrench, as one posted by Create's own wrench.
 */
@Pseudo
@Mixin(
        targets = "com.simibubi.create.content.equipment.wrench.WrenchEventHandler",
        priority = ProtectionPriority.VALUE,
        remap = false)
abstract class CreateWrenchHandlerMixin {

    private static final String HANDLE =
            "useOwnWrenchLogicForCreateBlocks("
                    + "Lnet/neoforged/neoforge/event/entity/player/"
                    + "PlayerInteractEvent$RightClickBlock;)V";

    @WrapMethod(method = HANDLE, require = 0)
    private static void eris$modbreak(
            PlayerInteractEvent.RightClickBlock event, Operation<Void> original) {
        ModBreakSupport.wrenching(event.getEntity());
        try {
            original.call(event);
        } finally {
            ModBreakSupport.wrenching(null);
        }
    }
}
