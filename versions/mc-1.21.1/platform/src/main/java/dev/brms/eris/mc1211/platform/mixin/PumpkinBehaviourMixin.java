// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.Dressing;
import dev.brms.eris.mc1211.platform.DressingBehaviour;
import net.minecraft.core.BlockPos;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CarvedPumpkinBlock;
import org.spongepowered.asm.mixin.Mixin;

/**
 * ADR-071 I5: a dispenser with a carved pumpkin ({@code DispenseItemBehavior$13}), which builds a
 * golem before it dresses anyone. Reason: as {@code WornBehaviourMixin}.
 */
@Mixin(
        targets = "net.minecraft.core.dispenser.DispenseItemBehavior$13",
        priority = ProtectionMixinPriority.VALUE)
abstract class PumpkinBehaviourMixin implements DressingBehaviour {

    @Override
    public boolean eris$dresses(BlockSource source, ItemStack stack) {
        BlockPos front = Dressing.front(source);
        return !(source.level().isEmptyBlock(front)
                        && ((CarvedPumpkinBlock) Blocks.CARVED_PUMPKIN)
                                .canSpawnGolem(source.level(), front))
                && Dressing.wears(source, stack);
    }
}
