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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.CaveVines;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-071 I4: {@code PlayerHarvestBlockEvent}. Target: the {@code popResource} of {@code
 * CaveVines#use}. Reason: asked before the glow berries drop and before the vine loses them. Only
 * players are asked about.
 */
@Mixin(value = CaveVines.class, priority = ProtectionMixinPriority.VALUE)
interface CaveVinesHarvestMixin {

    @WrapOperation(
            method = "use",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/Block;popResource(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/item/ItemStack;)V"),
            require = 1)
    private static void eris$harvest(
            Level level,
            BlockPos pos,
            ItemStack drop,
            Operation<Void> original,
            @Local(argsOnly = true) Entity entity,
            @Cancellable CallbackInfoReturnable<InteractionResult> ci) {
        ItemUseMixinSupport.Handler handler =
                entity instanceof Player player ? ItemUseMixinSupport.harvest(player) : null;
        if (handler == null) {
            original.call(level, pos, drop);
            return;
        }
        List<ItemStack> drops = handler.harvest((ServerPlayer) entity, level, pos, drop);
        if (drops == null) {
            ci.setReturnValue(InteractionResult.SUCCESS);
            return;
        }
        for (ItemStack stack : drops) {
            original.call(level, pos, stack);
        }
    }
}
