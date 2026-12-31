// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.ExperienceMixinSupport;
import dev.brms.eris.mc1211.platform.FurnaceMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.FurnaceResultSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-070 track B: who takes what from a furnace output. No NeoForge event carries both. */
@Mixin(value = FurnaceResultSlot.class, priority = ProtectionMixinPriority.VALUE)
abstract class FurnaceResultSlotMixin {

    @Shadow private int removeCount;

    /**
     * Target: the {@code awardUsedRecipesAndPopExperience} of {@code checkTakeAchievements}.
     * Reason: {@code FurnaceExtractEvent} names the player, the item and the amount. A take of no
     * items (a number key into an empty hotbar slot) notes nothing, as on Paper.
     */
    @WrapOperation(
            method = "checkTakeAchievements",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity;awardUsedRecipesAndPopExperience(Lnet/minecraft/server/level/ServerPlayer;)V"),
            require = 1)
    private void eris$taking(
            AbstractFurnaceBlockEntity furnace,
            ServerPlayer player,
            Operation<Void> original,
            @Local(argsOnly = true) ItemStack stack) {
        // Also noted for the block experience alone, so a take is never mistaken for a break.
        if (!FurnaceMixinSupport.listensExtract() && !ExperienceMixinSupport.listensBlock()) {
            original.call(furnace, player);
            return;
        }
        FurnaceMixinSupport.Taking previous =
                FurnaceMixinSupport.taking(
                        removeCount > 0
                                ? new FurnaceMixinSupport.Taking(
                                        player, furnace, stack, removeCount)
                                : null);
        try {
            original.call(furnace, player);
        } finally {
            FurnaceMixinSupport.taking(previous);
        }
    }
}
