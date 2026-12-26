// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.enchantment.effects.ReplaceBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-045: the enchantment effect {@code ReplaceBlock} sets blocks around an entity, frost walker
 * among them ({@code EntityBlockFormEvent}).
 */
@Mixin(value = ReplaceBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class ReplaceBlockMixin {

    /**
     * Target: the {@code getState} call of {@code ReplaceBlock#apply}. Reason: a refusal answers
     * the state already there, so the game's write reports no change and sends no game event.
     */
    @ModifyExpressionValue(
            method =
                    "apply(Lnet/minecraft/server/level/ServerLevel;ILnet/minecraft/world/item/enchantment/EnchantedItemInUse;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/levelgen/feature/stateproviders/BlockStateProvider;getState(Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private BlockState eris$form(
            BlockState state,
            @Local(argsOnly = true) ServerLevel level,
            @Local(argsOnly = true) Entity entity,
            @Local(ordinal = 0) BlockPos pos) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.form();
        if (handler == null || level.getBlockState(pos) == state) {
            return state;
        }
        BlockState formed = EntityWorldMixinSupport.formed(handler, level, entity, pos, state);
        return formed == null ? level.getBlockState(pos) : formed;
    }
}
