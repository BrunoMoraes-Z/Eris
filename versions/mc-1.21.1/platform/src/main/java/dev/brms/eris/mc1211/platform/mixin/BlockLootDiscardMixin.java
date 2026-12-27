// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.ModBreakSupport;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code Block#getDrops} with an entity and a tool. Reason (ADR-067): the wrenches of
 * Create and Applied Energistics 2 read the block's loot from it to hand it out. When a plugin
 * switched the drops of that take-down off, the loot is empty at its source; the list stays
 * mutable, so what a mod adds afterwards, such as the contents of a machine, is still given.
 * Without a plugin nothing is ever silenced.
 */
@Mixin(value = Block.class, priority = ProtectionMixinPriority.VALUE)
abstract class BlockLootDiscardMixin {

    @ModifyReturnValue(
            method =
                    "getDrops(Lnet/minecraft/world/level/block/state/BlockState;"
                            + "Lnet/minecraft/server/level/ServerLevel;"
                            + "Lnet/minecraft/core/BlockPos;"
                            + "Lnet/minecraft/world/level/block/entity/BlockEntity;"
                            + "Lnet/minecraft/world/entity/Entity;"
                            + "Lnet/minecraft/world/item/ItemStack;)Ljava/util/List;",
            at = @At("RETURN"),
            require = 1)
    private static List<ItemStack> eris$discardSwitchedOffLoot(
            List<ItemStack> drops,
            BlockState state,
            ServerLevel level,
            BlockPos pos,
            BlockEntity blockEntity,
            Entity entity,
            ItemStack tool) {
        return ModBreakSupport.isSilenced(entity) ? new ArrayList<>() : drops;
    }
}
