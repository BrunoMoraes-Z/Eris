// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.BlockActionMixinSupport;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BellBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** ADR-071 B6: {@code BellRingEvent}, for every way a bell rings. */
@Mixin(value = BellBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class BellRingMixin {

    /**
     * Target: the {@code BellBlockEntity#onHit} call of {@code attemptToRing}. Reason: refuse
     * before the sound, the swing and the game event; a refused ring answers false (no statistic).
     */
    @Inject(
            method =
                    "attemptToRing(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/entity/BellBlockEntity;onHit(Lnet/minecraft/core/Direction;)V"),
            cancellable = true,
            require = 1)
    private void eris$ring(
            Entity entity,
            Level level,
            BlockPos pos,
            Direction direction,
            CallbackInfoReturnable<Boolean> result) {
        BlockActionMixinSupport.Bell handler = BlockActionMixinSupport.bell();
        if (handler == null) {
            return;
        }
        ServerLevel server = FireMixinSupport.serverLevel(level);
        // The game fills a missing direction in from the block before this point.
        Direction side =
                direction != null ? direction : level.getBlockState(pos).getValue(BellBlock.FACING);
        if (server != null && handler.ringRefused(server, pos, side, entity)) {
            result.setReturnValue(false);
        }
    }
}
