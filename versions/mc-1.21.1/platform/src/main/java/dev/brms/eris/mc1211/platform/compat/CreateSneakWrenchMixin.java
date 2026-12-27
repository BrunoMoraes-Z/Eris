// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.compat;

import dev.brms.eris.mc1211.platform.ModBreakSupport;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Target: {@code onSneakWrenched} of Create's copycats, chain conveyors and tracks. Reason
 * (ADR-067): each hands something out (material, chains, curve rails) before it calls the interface
 * method that posts {@code BreakEvent}, so a refusal of that event came too late. Plugins are asked
 * here and not again for that event.
 */
@Pseudo
@Mixin(
        targets = {
            "com.simibubi.create.content.decoration.copycat.CopycatBlock",
            "com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorBlock",
            "com.simibubi.create.content.trains.track.TrackBlock"
        },
        priority = ProtectionPriority.VALUE,
        remap = false)
abstract class CreateSneakWrenchMixin {

    @Inject(
            method =
                    "onSneakWrenched(Lnet/minecraft/world/level/block/state/BlockState;"
                            + "Lnet/minecraft/world/item/context/UseOnContext;)"
                            + "Lnet/minecraft/world/InteractionResult;",
            at = @At("HEAD"),
            cancellable = true,
            require = 0)
    private void eris$ahead(
            BlockState state, UseOnContext context, CallbackInfoReturnable<InteractionResult> cir) {
        if (ModBreakSupport.refusedAhead(
                context.getLevel(), context.getClickedPos(), context.getPlayer())) {
            cir.setReturnValue(InteractionResult.SUCCESS);
        }
    }
}
