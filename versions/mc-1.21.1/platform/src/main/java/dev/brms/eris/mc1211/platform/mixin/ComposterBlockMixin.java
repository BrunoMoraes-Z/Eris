// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.CookingMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Target: {@code ComposterBlock}. Reason: {@code CompostItemEvent} and {@code
 * EntityCompostItemEvent} (ADR-071 I7). NeoForge has no event here. Entities are asked before their
 * item is consumed; hoppers cannot be refused and are asked inside {@code addItem}. Priority: the
 * protection one.
 */
@Mixin(value = ComposterBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class ComposterBlockMixin {

    private static final String GET_VALUE =
            "Lnet/minecraft/world/level/block/ComposterBlock;getValue(Lnet/minecraft/world/item/ItemStack;)F";

    /**
     * Target: the state argument of {@code getContainer}. Reason: NeoForge's composter item handler
     * reads the block anew at every call and passes whatever is there. A plugin's handler, also of
     * an inventory move, may remove the composter while an item moves, and the next call would
     * throw. A level of 7 is the game's own "takes nothing". Acts only on a state without a
     * composter level, where the game would throw.
     */
    @ModifyVariable(method = "getContainer", at = @At("HEAD"), argsOnly = true, require = 1)
    private BlockState eris$gone(BlockState state) {
        if (state.hasProperty(ComposterBlock.LEVEL)) {
            return state;
        }
        return ((Block) (Object) this)
                .defaultBlockState()
                .setValue(ComposterBlock.LEVEL, ComposterBlock.MAX_LEVEL);
    }

    /**
     * Target: the first {@code isClientSide} of {@code useItemOn}, which guards the composting.
     * Reason: true skips the insert, the statistic and the consumption.
     */
    @ModifyExpressionValue(
            method = "useItemOn",
            at =
                    @At(
                            value = "FIELD",
                            target = "Lnet/minecraft/world/level/Level;isClientSide:Z",
                            ordinal = 0),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$use(
            boolean client,
            @Local(argsOnly = true) ItemStack stack,
            @Local(argsOnly = true) BlockState state,
            @Local(argsOnly = true) Level level,
            @Local(argsOnly = true) BlockPos pos,
            @Local(argsOnly = true) Player player) {
        return client
                || CookingMixinSupport.playerRefused(
                        level, pos, state, stack, player, ComposterBlock.getValue(stack));
    }

    /**
     * Target: the {@code getValue} of {@code insertItem}, the path of villagers. Reason: a value of
     * 0 or less is the game's own "nothing is inserted".
     */
    @ModifyExpressionValue(
            method = "insertItem",
            at = @At(value = "INVOKE", target = GET_VALUE),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static float eris$insert(
            float chance,
            @Local(argsOnly = true) Entity entity,
            @Local(argsOnly = true) BlockState state,
            @Local(argsOnly = true) ServerLevel level,
            @Local(argsOnly = true) ItemStack stack,
            @Local(argsOnly = true) BlockPos pos) {
        return CookingMixinSupport.insertChance(level, pos, state, stack, entity, chance);
    }

    /**
     * Target: the {@code getValue} of {@code addItem}, the chance it rolls with. Reason: the
     * event's {@code willRaiseLevel}, and the question for hoppers, which only pass here.
     */
    @ModifyExpressionValue(
            method = "addItem",
            at = @At(value = "INVOKE", target = GET_VALUE),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private static float eris$add(
            float chance,
            @Local(argsOnly = true) Entity entity,
            @Local(argsOnly = true) BlockState state,
            @Local(argsOnly = true) LevelAccessor level,
            @Local(argsOnly = true) BlockPos pos,
            @Local(argsOnly = true) ItemStack stack) {
        return CookingMixinSupport.addChance(level, pos, state, stack, entity, chance);
    }
}
