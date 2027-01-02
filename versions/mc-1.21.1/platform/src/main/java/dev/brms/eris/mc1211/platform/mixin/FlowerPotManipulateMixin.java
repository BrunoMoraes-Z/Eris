// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.HandItemMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** ADR-071 I1: a plant put in or taken out of a pot ({@code PlayerFlowerPotManipulateEvent}). */
@Mixin(value = FlowerPotBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class FlowerPotManipulateMixin {

    /**
     * Target: the {@code setBlock} of {@code useItemOn}, after NeoForge's pot lookup and the test
     * of an empty pot. Reason: nothing has changed or been used up yet.
     */
    @Inject(
            method = "useItemOn",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            cancellable = true,
            require = 1)
    private void eris$fill(
            ItemStack stack,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hit,
            CallbackInfoReturnable<ItemInteractionResult> callback) {
        HandItemMixinSupport.Handler handler = HandItemMixinSupport.pot();
        ServerPlayer asked = handler == null ? null : HandItemMixinSupport.asked(player);
        if (asked != null && handler.potRefused(asked, level, pos, state, stack, true)) {
            callback.setReturnValue(ItemInteractionResult.CONSUME);
        }
    }

    /**
     * Target: the {@code addItem} of {@code useWithoutItem}. Reason: the plant is not yet handed
     * out; a refusal answers PASS, as Paper does. Not for a player who is gone: after PASS the game
     * goes on to use the held item, which would place a block the saved player still has.
     */
    @Inject(
            method = "useWithoutItem",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/player/Player;addItem(Lnet/minecraft/world/item/ItemStack;)Z"),
            cancellable = true,
            require = 1)
    private void eris$empty(
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            BlockHitResult hit,
            CallbackInfoReturnable<InteractionResult> callback) {
        HandItemMixinSupport.Handler handler = HandItemMixinSupport.pot();
        ServerPlayer asked = handler == null ? null : HandItemMixinSupport.asked(player);
        if (asked == null) {
            return;
        }
        ItemStack plant = new ItemStack(((FlowerPotBlock) (Object) this).getPotted());
        if (handler.potRefused(asked, level, pos, state, plant, false)) {
            callback.setReturnValue(
                    HandItemMixinSupport.gone(asked)
                            ? InteractionResult.CONSUME
                            : InteractionResult.PASS);
        }
    }
}
