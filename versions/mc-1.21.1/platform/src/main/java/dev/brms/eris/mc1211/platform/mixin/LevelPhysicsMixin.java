// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.PhysicsMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 H1: {@code BlockPhysicsEvent} before the shape updates that follow a block change, Paper's
 * site in {@code notifyAndUpdatePhysics} (NeoForge's {@code markAndNotifyBlock}). A refusal skips
 * the shape updates of the new state and nothing else.
 */
@Mixin(value = Level.class, priority = ProtectionMixinPriority.VALUE)
public abstract class LevelPhysicsMixin {

    /**
     * Set by a refusal and read by the next call of the same method, with no code in between, so a
     * nested change cannot see it. A mod's own threads are never asked and never set it.
     */
    @Unique private boolean eris$shapesRefused;

    /** Target: the direct shape updates of the new state. */
    @WrapWithCondition(
            method = "markAndNotifyBlock",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/state/BlockState;updateNeighbourShapes(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;II)V"),
            require = 1)
    private boolean eris$physics(
            BlockState state, LevelAccessor level, BlockPos pos, int flags, int limit) {
        PhysicsMixinSupport.Handler handler = PhysicsMixinSupport.handler();
        if (handler == null || !handler.refused((Level) (Object) this, state, pos, pos, false)) {
            return true;
        }
        eris$shapesRefused = true;
        return false;
    }

    /** Target: the indirect shape updates of the new state (the second such call). */
    @WrapWithCondition(
            method = "markAndNotifyBlock",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/state/BlockState;updateIndirectNeighbourShapes(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;II)V",
                            ordinal = 1),
            require = 1)
    private boolean eris$indirect(
            BlockState state, LevelAccessor level, BlockPos pos, int flags, int limit) {
        if (!eris$shapesRefused) {
            return true;
        }
        eris$shapesRefused = false;
        return false;
    }
}
