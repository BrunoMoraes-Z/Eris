// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import dev.brms.eris.mc1211.platform.FluidMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-039: what a fluid is about to set. A fire result (lava, and any fluid interaction declared
 * with one) is {@code BlockIgniteEvent} with cause {@code LAVA}; any other result (stone,
 * cobblestone, obsidian, basalt, a mod fluid's own) is {@code BlockFormEvent}. NeoForge's {@code
 * FluidPlaceBlockEvent} ignores a cancel, so the hook is on the value its hook method returns,
 * after every listener. A mod that registers its own interaction code and sets the block itself
 * does not come through here.
 */
@Mixin(value = EventHooks.class, priority = ProtectionMixinPriority.VALUE)
abstract class FluidPlaceMixin {

    /**
     * Target: the return of {@code EventHooks#fireFluidPlaceBlockEvent}. Reason: a refusal answers
     * the state already there, so the caller's write changes nothing.
     */
    @ModifyReturnValue(
            method =
                    "fireFluidPlaceBlockEvent(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("RETURN"),
            require = 1)
    private static BlockState eris$fluidPlace(
            BlockState placed,
            LevelAccessor level,
            BlockPos pos,
            BlockPos liquidPos,
            BlockState proposed) {
        FluidMixinSupport.Place handler = FluidMixinSupport.place();
        if (handler == null) {
            return placed;
        }
        ServerLevel server = FireMixinSupport.serverLevel(level);
        return server == null ? placed : handler.placed(server, pos, liquidPos, placed);
    }
}
