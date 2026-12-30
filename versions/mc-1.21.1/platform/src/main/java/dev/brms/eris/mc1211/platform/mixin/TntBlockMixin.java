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
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-071 B6: {@code TNTPrimeEvent} (Bukkit's and Paper's) at the callers of the block, so a
 * refusal leaves the block, the item and the drops untouched. Explosion, fire and dispenser have
 * sites of their own.
 */
@Mixin(value = TntBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class TntBlockMixin {

    private static final String CAUGHT =
            "Lnet/minecraft/world/level/block/TntBlock;onCaughtFire(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;Lnet/minecraft/world/entity/LivingEntity;)V";
    private static final String REMOVE =
            "Lnet/minecraft/world/level/Level;removeBlock(Lnet/minecraft/core/BlockPos;Z)Z";

    /** Target: the priming of {@code onPlace}. Reason: a powered TNT was placed. */
    @WrapOperation(method = "onPlace", at = @At(value = "INVOKE", target = CAUGHT), require = 1)
    private void eris$placed(
            TntBlock block,
            BlockState state,
            Level level,
            BlockPos pos,
            Direction face,
            LivingEntity igniter,
            Operation<Void> original,
            @Share("eris$refused") LocalBooleanRef refused) {
        refused.set(
                BlockActionMixinSupport.tntRefused(
                        level, pos, TntPrime.Cause.REDSTONE, TntPrime.Reason.REDSTONE, null, null));
        if (!refused.get()) {
            original.call(block, state, level, pos, face, igniter);
        }
    }

    /** Target: the removal of {@code onPlace}. Reason: a refused TNT stays. */
    @WrapWithCondition(method = "onPlace", at = @At(value = "INVOKE", target = REMOVE), require = 1)
    private boolean eris$placedRemoval(
            Level level,
            BlockPos pos,
            boolean moving,
            @Share("eris$refused") LocalBooleanRef refused) {
        return !refused.get();
    }

    /** Target: the priming of {@code neighborChanged}. Reason: redstone reached it. */
    @WrapOperation(
            method = "neighborChanged",
            at = @At(value = "INVOKE", target = CAUGHT),
            require = 1)
    private void eris$powered(
            TntBlock block,
            BlockState state,
            Level level,
            BlockPos pos,
            Direction face,
            LivingEntity igniter,
            Operation<Void> original,
            @Local(argsOnly = true, ordinal = 1) BlockPos source,
            @Share("eris$refused") LocalBooleanRef refused) {
        refused.set(
                BlockActionMixinSupport.tntRefused(
                        level,
                        pos,
                        TntPrime.Cause.REDSTONE,
                        TntPrime.Reason.REDSTONE,
                        null,
                        source));
        if (!refused.get()) {
            original.call(block, state, level, pos, face, igniter);
        }
    }

    /** Target: the removal of {@code neighborChanged}. Reason: a refused TNT stays. */
    @WrapWithCondition(
            method = "neighborChanged",
            at = @At(value = "INVOKE", target = REMOVE),
            require = 1)
    private boolean eris$poweredRemoval(
            Level level,
            BlockPos pos,
            boolean moving,
            @Share("eris$refused") LocalBooleanRef refused) {
        return !refused.get();
    }

    /**
     * Target: the priming of {@code playerWillDestroy} (an unstable TNT). Reason: Bukkit's event
     * only, as on Paper; the break itself goes on.
     */
    @WrapOperation(
            method = "playerWillDestroy",
            at = @At(value = "INVOKE", target = CAUGHT),
            require = 1)
    private void eris$broken(
            TntBlock block,
            BlockState state,
            Level level,
            BlockPos pos,
            Direction face,
            LivingEntity igniter,
            Operation<Void> original,
            @Local(argsOnly = true) Player player) {
        if (!BlockActionMixinSupport.tntRefused(
                level, pos, TntPrime.Cause.BLOCK_BREAK, null, player, null)) {
            original.call(block, state, level, pos, face, igniter);
        }
    }

    /**
     * Target: the priming of {@code useItemOn} (flint and steel, fire charge). Reason: asked before
     * the block, the item or the statistic change. A refusal ends the use, and the client, which
     * predicted it, is sent the block and its inventory again. A handler that changed the stack in
     * the hand refuses it too.
     */
    @Inject(
            method = "useItemOn",
            at = @At(value = "INVOKE", target = CAUGHT),
            cancellable = true,
            require = 1)
    private void eris$used(
            ItemStack stack,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hit,
            CallbackInfoReturnable<ItemInteractionResult> result) {
        if (BlockActionMixinSupport.tnt() == null || !(level instanceof ServerLevel server)) {
            return;
        }
        Item item = stack.getItem();
        int count = stack.getCount();
        boolean held = player.getItemInHand(hand) == stack;
        boolean refused =
                BlockActionMixinSupport.tntRefused(
                        level, pos, TntPrime.Cause.PLAYER, TntPrime.Reason.ITEM, player, null);
        boolean changed =
                !player.isAlive()
                        || player instanceof ServerPlayer gone && gone.hasDisconnected()
                        || held && player.getItemInHand(hand) != stack
                        || stack.getItem() != item
                        || stack.getCount() != count;
        if (refused || changed) {
            if (player instanceof ServerPlayer real && real.connection != null) {
                real.connection.send(new ClientboundBlockUpdatePacket(server, pos));
                real.containerMenu.sendAllDataToRemote();
            }
            result.setReturnValue(ItemInteractionResult.CONSUME);
        }
    }

    /** Target: the priming of {@code onProjectileHit}. Reason: a burning projectile hit it. */
    @WrapOperation(
            method = "onProjectileHit",
            at = @At(value = "INVOKE", target = CAUGHT),
            require = 1)
    private void eris$shot(
            TntBlock block,
            BlockState state,
            Level level,
            BlockPos pos,
            Direction face,
            LivingEntity igniter,
            Operation<Void> original,
            @Local(argsOnly = true) Projectile projectile,
            @Share("eris$refused") LocalBooleanRef refused) {
        refused.set(
                BlockActionMixinSupport.tntRefused(
                        level,
                        pos,
                        TntPrime.Cause.PROJECTILE,
                        TntPrime.Reason.PROJECTILE,
                        projectile,
                        null));
        if (!refused.get()) {
            original.call(block, state, level, pos, face, igniter);
        }
    }

    /** Target: the removal of {@code onProjectileHit}. Reason: a refused TNT stays. */
    @WrapWithCondition(
            method = "onProjectileHit",
            at = @At(value = "INVOKE", target = REMOVE),
            require = 1)
    private boolean eris$shotRemoval(
            Level level,
            BlockPos pos,
            boolean moving,
            @Share("eris$refused") LocalBooleanRef refused) {
        return !refused.get();
    }
}
