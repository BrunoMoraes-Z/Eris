// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.compat;

import dev.brms.eris.mc1211.platform.ModBreakSupport;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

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

    @Inject(method = HANDLE, at = @At("HEAD"), require = 0)
    private static void eris$modbreakStart(
            PlayerInteractEvent.RightClickBlock event, CallbackInfo ci) {
        ModBreakSupport.wrenching(event.getEntity());
    }

    @Inject(method = HANDLE, at = @At("RETURN"), require = 0)
    private static void eris$modbreakEnd(
            PlayerInteractEvent.RightClickBlock event, CallbackInfo ci) {
        ModBreakSupport.wrenching(null);
    }
}
