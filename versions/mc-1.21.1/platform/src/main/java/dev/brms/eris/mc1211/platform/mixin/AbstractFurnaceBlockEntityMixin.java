// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.FurnaceMixinSupport;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

/**
 * ADR-070 track B: the fuel a furnace lights and the experience a player takes. No NeoForge event
 * exists. A mod furnace that extends the class and uses its tick is asked too.
 */
@Mixin(value = AbstractFurnaceBlockEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class AbstractFurnaceBlockEntityMixin {

    @Shadow int cookingProgress;
    @Shadow int cookingTotalTime;
    @Shadow protected NonNullList<ItemStack> items;

    private static final String CAN_BURN =
            "Lnet/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity;canBurn(Lnet/minecraft/core/RegistryAccess;Lnet/minecraft/world/item/crafting/RecipeHolder;Lnet/minecraft/core/NonNullList;ILnet/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity;)Z";

    @Shadow
    private static boolean canBurn(
            RegistryAccess registries,
            @Nullable RecipeHolder<?> recipe,
            NonNullList<ItemStack> items,
            int limit,
            AbstractFurnaceBlockEntity furnace) {
        throw new AssertionError();
    }

    private static final String BURN_DURATION =
            "Lnet/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity;getBurnDuration(Lnet/minecraft/world/item/ItemStack;)I";

    /**
     * Target: the {@code getBurnDuration} of {@code serverTick}. Reason: {@code FurnaceBurnEvent};
     * 0 ticks is the game's own answer for "no fuel", so nothing is consumed.
     */
    @ModifyExpressionValue(
            method = "serverTick",
            at = @At(value = "INVOKE", target = BURN_DURATION),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static int eris$burn(
            int ticks,
            @Local(argsOnly = true) AbstractFurnaceBlockEntity furnace,
            @Local(ordinal = 0) ItemStack fuel) {
        return FurnaceMixinSupport.burnTicks(furnace, fuel, ticks);
    }

    /**
     * Target: the first {@code isLit} after {@code getBurnDuration}, the test that guards the
     * consumption. Reason: {@code FurnaceBurnEvent} may light the furnace and keep the fuel.
     */
    @ModifyExpressionValue(
            method = "serverTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity;isLit()Z",
                            ordinal = 0),
            slice = @Slice(from = @At(value = "INVOKE", target = BURN_DURATION)),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static boolean eris$useFuel(
            boolean lit, @Local(argsOnly = true) AbstractFurnaceBlockEntity furnace) {
        return FurnaceMixinSupport.useFurnaceFuel(furnace, lit);
    }

    /**
     * Target: the {@code canBurn} of {@code serverTick} after {@code getBurnDuration}, the test
     * before {@code cookingProgress++}. Reason: {@code FurnaceStartSmeltEvent}; false is the game's
     * own branch for "cannot cook", which starts the item over.
     */
    @ModifyExpressionValue(
            method = "serverTick",
            at = @At(value = "INVOKE", target = CAN_BURN, ordinal = 0),
            slice = @Slice(from = @At(value = "INVOKE", target = BURN_DURATION)),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static boolean eris$start(
            boolean cooks,
            @Local(argsOnly = true) AbstractFurnaceBlockEntity furnace,
            @Local RecipeHolder<?> recipe) {
        AbstractFurnaceBlockEntityMixin self = (AbstractFurnaceBlockEntityMixin) (Object) furnace;
        if (!cooks || !FurnaceMixinSupport.listensStart() || self.cookingProgress != 0) {
            return cooks;
        }
        int total = FurnaceMixinSupport.startSmelt(furnace, recipe, self.cookingTotalTime);
        if (total < 0) {
            return false;
        }
        self.cookingTotalTime = total;
        return true;
    }

    /**
     * Target: the {@code canBurn} of {@code burn}. Reason: {@code FurnaceSmeltEvent}; false takes
     * nothing. {@code burn} shrinks the input even when the result does not fit, so the game's test
     * is asked again after a plugin that kept the result: it may have filled the output.
     */
    @ModifyExpressionValue(
            method = "burn",
            at = @At(value = "INVOKE", target = CAN_BURN),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static boolean eris$smelt(
            boolean cooks,
            @Local(argsOnly = true) RegistryAccess registries,
            @Local(argsOnly = true) RecipeHolder<?> recipe,
            @Local(argsOnly = true) NonNullList<ItemStack> list,
            @Local(argsOnly = true) int limit,
            @Local(argsOnly = true) AbstractFurnaceBlockEntity furnace) {
        if (!cooks) {
            return false;
        }
        FurnaceMixinSupport.SmeltAnswer answer = FurnaceMixinSupport.smelt(furnace, recipe);
        if (answer == null) {
            return true;
        }
        // burn works on the list it was given. A reload of the block's data leaves it behind:
        // nothing would be consumed, yet the recipe would count as used and pay experience.
        AbstractFurnaceBlockEntityMixin self = (AbstractFurnaceBlockEntityMixin) (Object) furnace;
        return !answer.refused()
                && list == self.items
                && (answer.result() != null || canBurn(registries, recipe, list, limit, furnace));
    }

    /** Target: the {@code assemble} of {@code burn}. Reason: a result the event's handler set. */
    @ModifyExpressionValue(
            method = "burn",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/crafting/AbstractCookingRecipe;assemble(Lnet/minecraft/world/item/crafting/SingleRecipeInput;Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/world/item/ItemStack;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static ItemStack eris$smelted(ItemStack result) {
        return FurnaceMixinSupport.smelted(result);
    }

    /**
     * Target: the {@code setBlock} of {@code serverTick}. Reason: a plugin asked during the tick
     * may have broken the furnace, and the stale state would put it back after its drops.
     */
    @WrapOperation(
            method = "serverTick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 1)
    private static boolean eris$keepRemoved(
            Level level,
            BlockPos pos,
            BlockState state,
            int flags,
            Operation<Boolean> original,
            @Local(argsOnly = true) AbstractFurnaceBlockEntity furnace) {
        return FurnaceMixinSupport.mayWriteState(furnace)
                && original.call(level, pos, state, flags);
    }

    /**
     * Target: the {@code ExperienceOrb.award} of {@code createExperience}. Reason: {@code
     * FurnaceExtractEvent} changes the experience of each recipe, and {@code BlockExpEvent} when no
     * player takes (ADR-071 track X1).
     */
    @WrapOperation(
            method = "createExperience",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/ExperienceOrb;award(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/phys/Vec3;I)V"),
            require = 1)
    private static void eris$experience(
            ServerLevel level, Vec3 at, int experience, Operation<Void> original) {
        original.call(level, at, FurnaceMixinSupport.experience(level, experience));
    }
}
