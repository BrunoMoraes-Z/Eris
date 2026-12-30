// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dev.brms.eris.mc1211.platform.TargetBlockSupport;
import net.minecraft.advancements.critereon.TargetBlockTrigger;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.TargetBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code TargetBlock}. Reason: {@code TargetHitEvent} (ADR-071). As on Paper a refused hit
 * powers nothing and awards nothing, and it is asked even when a power tick is already pending.
 */
@Mixin(value = TargetBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class TargetBlockMixin {

    /**
     * Target: the signal strength of the hit, after mods changed it. Reason: the plugins decide it,
     * or refuse the hit.
     */
    @ModifyExpressionValue(
            method = "updateRedstoneOutput",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/TargetBlock;getRedstoneStrength(Lnet/minecraft/world/phys/BlockHitResult;Lnet/minecraft/world/phys/Vec3;)I"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static int eris$strength(
            int strength,
            @Local(argsOnly = true) LevelAccessor world,
            @Local(argsOnly = true) BlockHitResult ray,
            @Local(argsOnly = true) Entity entity) {
        TargetBlockSupport.Handler hook = TargetBlockSupport.handler();
        if (hook == null
                || !(world instanceof Level level)
                || level.isClientSide()
                || !level.getServer().isSameThread()) {
            return strength;
        }
        TargetBlockSupport.Verdict verdict = hook.hit(level, ray, entity, strength);
        TargetBlockSupport.refused(verdict.cancelled());
        return verdict.strength();
    }

    /**
     * Target: the power of the block. Reason: none for a refused hit, and none for a block a
     * handler removed, which writing the old state would bring back.
     */
    @WrapWithCondition(
            method = "updateRedstoneOutput",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/TargetBlock;setOutputPower(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/world/level/block/state/BlockState;ILnet/minecraft/core/BlockPos;I)V"),
            require = 1)
    private static boolean eris$powers(
            LevelAccessor world, BlockState state, int power, BlockPos pos, int delay) {
        return TargetBlockSupport.handler() == null
                || !TargetBlockSupport.refused() && world.getBlockState(pos).is(state.getBlock());
    }

    /**
     * Target: the whole update. Reason: take the refusal along to the two awards that follow it.
     */
    @WrapOperation(
            method = "onProjectileHit",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/TargetBlock;updateRedstoneOutput(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/phys/BlockHitResult;Lnet/minecraft/world/entity/Entity;)I"),
            require = 1)
    private int eris$update(
            LevelAccessor world,
            BlockState state,
            BlockHitResult ray,
            Entity entity,
            Operation<Integer> original,
            @Share("refused") LocalBooleanRef refused) {
        TargetBlockSupport.refused(false);
        int strength = original.call(world, state, ray, entity);
        refused.set(TargetBlockSupport.refused());
        TargetBlockSupport.refused(false);
        return strength;
    }

    @WrapWithCondition(
            method = "onProjectileHit",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerPlayer;awardStat(Lnet/minecraft/resources/ResourceLocation;)V"),
            require = 1)
    private boolean eris$stat(
            ServerPlayer player, ResourceLocation stat, @Share("refused") LocalBooleanRef refused) {
        return !refused.get();
    }

    @WrapWithCondition(
            method = "onProjectileHit",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/advancements/critereon/TargetBlockTrigger;trigger(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;I)V"),
            require = 1)
    private boolean eris$criterion(
            TargetBlockTrigger trigger,
            ServerPlayer player,
            Entity projectile,
            Vec3 at,
            int strength,
            @Share("refused") LocalBooleanRef refused) {
        return !refused.get();
    }
}
