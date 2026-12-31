// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.Dressing;
import dev.brms.eris.mc1211.platform.DressingBehaviour;
import net.minecraft.core.BlockPos;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.WitherSkullBlock;
import org.spongepowered.asm.mixin.Mixin;

/**
 * ADR-071 I5: a dispenser with a wither skeleton skull ({@code DispenseItemBehavior$12}), which
 * builds the wither before it dresses anyone. Reason: as {@code WornBehaviourMixin}.
 */
@Mixin(
        targets = "net.minecraft.core.dispenser.DispenseItemBehavior$12",
        priority = ProtectionMixinPriority.VALUE)
abstract class WitherSkullBehaviourMixin implements DressingBehaviour {

    @Override
    public boolean eris$dresses(BlockSource source, ItemStack stack) {
        BlockPos front = Dressing.front(source);
        return !(source.level().isEmptyBlock(front)
                        && WitherSkullBlock.canSpawnMob(source.level(), front, stack))
                && Dressing.wears(source, stack);
    }
}
