// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dev.brms.eris.bridge.TntPrime;
import dev.brms.eris.mc1211.platform.BlockActionMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.OptionalDispenseItemBehavior;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 B6: a dispenser with flint and steel priming TNT ({@code DispenseItemBehavior$8}),
 * Bukkit's {@code TNTPrimeEvent} only, as on Paper. A refusal counts as a failed dispense, so the
 * tool is not worn.
 */
@Mixin(
        targets = "net.minecraft.core.dispenser.DispenseItemBehavior$8",
        priority = ProtectionMixinPriority.VALUE)
abstract class TntDispenseMixin {

    /** Target: the {@code onCaughtFire} call of {@code execute}. Reason: it primes the TNT. */
    @WrapOperation(
            method = "execute",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/state/BlockState;onCaughtFire(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Lnet/minecraft/world/entity/LivingEntity;)V"),
            require = 1)
    private void eris$dispensed(
            BlockState state,
            Level level,
            BlockPos pos,
            Direction face,
            LivingEntity igniter,
            Operation<Void> original,
            @Local(argsOnly = true) BlockSource source,
            @Share("eris$refused") LocalBooleanRef refused) {
        refused.set(
                state.getBlock() instanceof TntBlock
                        && BlockActionMixinSupport.tntRefused(
                                level, pos, TntPrime.Cause.DISPENSER, null, null, source.pos()));
        if (refused.get()) {
            ((OptionalDispenseItemBehavior) (Object) this).setSuccess(false);
        } else {
            original.call(state, level, pos, face, igniter);
        }
    }

    /** Target: the removal that follows for TNT. Reason: a refused TNT stays. */
    @WrapWithCondition(
            method = "execute",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;removeBlock(Lnet/minecraft/core/BlockPos;Z)Z"),
            require = 1)
    private boolean eris$dispensedRemoval(
            ServerLevel level,
            BlockPos pos,
            boolean moving,
            @Share("eris$refused") LocalBooleanRef refused) {
        return !refused.get();
    }
}
