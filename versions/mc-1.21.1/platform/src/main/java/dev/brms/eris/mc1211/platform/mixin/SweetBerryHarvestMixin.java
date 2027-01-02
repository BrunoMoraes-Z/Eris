// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Cancellable;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.ItemUseMixinSupport;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-071 I4: {@code PlayerHarvestBlockEvent}. Target: the {@code popResource} of {@code
 * SweetBerryBushBlock#useWithoutItem}. Reason: asked before the berries drop and before the bush
 * loses them; a refusal leaves the bush as it is.
 */
@Mixin(value = SweetBerryBushBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class SweetBerryHarvestMixin {

    @WrapOperation(
            method = "useWithoutItem",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/SweetBerryBushBlock;popResource(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/item/ItemStack;)V"),
            require = 1)
    private void eris$harvest(
            Level level,
            BlockPos pos,
            ItemStack drop,
            Operation<Void> original,
            @Local(argsOnly = true) Player player,
            @Cancellable CallbackInfoReturnable<InteractionResult> ci) {
        ItemUseMixinSupport.Handler handler = ItemUseMixinSupport.harvest(player);
        if (handler == null) {
            original.call(level, pos, drop);
            return;
        }
        List<ItemStack> drops = handler.harvest((ServerPlayer) player, level, pos, drop);
        if (drops == null) {
            ci.setReturnValue(InteractionResult.SUCCESS);
            return;
        }
        for (ItemStack stack : drops) {
            original.call(level, pos, stack);
        }
    }
}
