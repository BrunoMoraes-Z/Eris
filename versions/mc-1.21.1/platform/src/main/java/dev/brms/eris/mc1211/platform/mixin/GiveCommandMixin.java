// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.DropSupport;
import net.minecraft.server.commands.GiveCommand;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the first {@code drop} call of {@code GiveCommand#giveItem}, the pickup animation after
 * the items already went into the inventory. Reason: it is not a real item, so a plugin that
 * cancelled it would be given one more. Paper 1.21.1 fires no drop event for it; neither does Eris
 * when something listens.
 */
@Mixin(value = GiveCommand.class, priority = 1100)
abstract class GiveCommandMixin {

    @WrapOperation(
            method = "giveItem",
            at = @At(value = "INVOKE", target = DropTargets.SERVER_DROP, ordinal = 0),
            require = 1)
    private static ItemEntity eris$animation(
            ServerPlayer player,
            ItemStack stack,
            boolean includeName,
            Operation<ItemEntity> original) {
        if (!DropSupport.active()) {
            return original.call(player, stack, includeName);
        }
        return player.drop(stack, false, includeName);
    }
}
