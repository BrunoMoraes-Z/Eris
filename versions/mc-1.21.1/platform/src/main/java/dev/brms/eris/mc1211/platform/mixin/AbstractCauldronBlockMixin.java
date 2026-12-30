// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.FluidMixinSupport;
import dev.brms.eris.mc1211.platform.LevelChangeMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.cauldron.CauldronInteraction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractCauldronBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071: a bottle or a washable item at a cauldron ({@code CauldronLevelChangeEvent}). Their
 * interactions are lambdas whose names differ between builds, so the question is asked where the
 * game calls them, with each one's own condition, before anything moves. An interaction a mod put
 * in the place of the game's is its own and is not asked about. Buckets are asked in their helpers,
 * for which the clicked face is noted here.
 */
@Mixin(value = AbstractCauldronBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class AbstractCauldronBlockMixin {

    @Shadow @Final protected CauldronInteraction.InteractionMap interactions;

    /**
     * Target: the {@code CauldronInteraction#interact} call of {@code
     * AbstractCauldronBlock#useItemOn}. Reason: ask before the item is consumed.
     */
    @WrapOperation(
            method = "useItemOn",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/core/cauldron/CauldronInteraction;interact(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/ItemInteractionResult;"),
            require = 1)
    private ItemInteractionResult eris$interact(
            CauldronInteraction interaction,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            ItemStack stack,
            Operation<ItemInteractionResult> original) {
        LevelChangeMixinSupport.Cauldron handler = LevelChangeMixinSupport.cauldron();
        if (handler == null || level.isClientSide) {
            return original.call(interaction, state, level, pos, player, hand, stack);
        }
        LevelChangeMixinSupport.Reason reason = null;
        BlockState next = null;
        boolean filled = state.hasProperty(LayeredCauldronBlock.LEVEL);
        if (interaction == CauldronInteraction.DYED_ITEM) {
            if (filled && stack.is(ItemTags.DYEABLE) && stack.has(DataComponents.DYED_COLOR)) {
                reason = LevelChangeMixinSupport.Reason.ARMOR_WASH;
                next = eris$lowered(state);
            }
        } else if (interaction == CauldronInteraction.BANNER) {
            if (filled
                    && !stack.getOrDefault(
                                    DataComponents.BANNER_PATTERNS, BannerPatternLayers.EMPTY)
                            .layers()
                            .isEmpty()) {
                reason = LevelChangeMixinSupport.Reason.BANNER_WASH;
                next = eris$lowered(state);
            }
        } else if (interaction == CauldronInteraction.SHULKER_BOX) {
            if (filled && Block.byItem(stack.getItem()) instanceof ShulkerBoxBlock) {
                reason = LevelChangeMixinSupport.Reason.SHULKER_WASH;
                next = eris$lowered(state);
            }
        } else if (interaction
                .getClass()
                .getName()
                .startsWith(CauldronInteraction.class.getName())) {
            // The game's own bottle lambdas.
            if (stack.is(Items.GLASS_BOTTLE)) {
                if (filled && interactions == CauldronInteraction.WATER) {
                    reason = LevelChangeMixinSupport.Reason.BOTTLE_FILL;
                    next = eris$lowered(state);
                }
            } else if (stack.is(Items.POTION)) {
                PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
                if (contents != null && contents.is(Potions.WATER)) {
                    if (interactions == CauldronInteraction.EMPTY) {
                        reason = LevelChangeMixinSupport.Reason.BOTTLE_EMPTY;
                        next = Blocks.WATER_CAULDRON.defaultBlockState();
                    } else if (filled
                            && interactions == CauldronInteraction.WATER
                            && state.getValue(LayeredCauldronBlock.LEVEL) != 3) {
                        reason = LevelChangeMixinSupport.Reason.BOTTLE_EMPTY;
                        next = state.cycle(LayeredCauldronBlock.LEVEL);
                    }
                }
            }
        }
        if (reason == null) {
            return original.call(interaction, state, level, pos, player, hand, stack);
        }
        BlockState result =
                LevelChangeMixinSupport.cauldronUse(
                        handler, level, pos, next, player, hand, stack, reason);
        if (result == null) {
            return ItemInteractionResult.SUCCESS;
        }
        ItemInteractionResult done =
                original.call(interaction, state, level, pos, player, hand, stack);
        if (result != next) {
            level.setBlockAndUpdate(pos, result);
        }
        return done;
    }

    /**
     * Target: the same {@code CauldronInteraction#interact} call. Reason: the bucket helpers it
     * reaches need the clicked face for the bucket events and do not get it. Only while a plugin
     * listens to one; real players only (ADR-016).
     */
    @WrapOperation(
            method = "useItemOn",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/core/cauldron/CauldronInteraction;interact(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/ItemInteractionResult;"),
            require = 1)
    private ItemInteractionResult eris$face(
            CauldronInteraction interaction,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            ItemStack stack,
            Operation<ItemInteractionResult> original,
            @Local(argsOnly = true) BlockHitResult hit) {
        if (FluidMixinSupport.bucket() == null
                || level.isClientSide
                || !(player instanceof ServerPlayer)
                || player instanceof FakePlayer) {
            return original.call(interaction, state, level, pos, player, hand, stack);
        }
        FluidMixinSupport.CauldronClick before =
                FluidMixinSupport.noteCauldronClick(
                        new FluidMixinSupport.CauldronClick(
                                player, level, pos, hit.getDirection()));
        try {
            return original.call(interaction, state, level, pos, player, hand, stack);
        } finally {
            FluidMixinSupport.noteCauldronClick(before);
        }
    }

    @Unique
    private static BlockState eris$lowered(BlockState state) {
        int left = state.getValue(LayeredCauldronBlock.LEVEL) - 1;
        return left == 0
                ? Blocks.CAULDRON.defaultBlockState()
                : state.setValue(LayeredCauldronBlock.LEVEL, left);
    }
}
