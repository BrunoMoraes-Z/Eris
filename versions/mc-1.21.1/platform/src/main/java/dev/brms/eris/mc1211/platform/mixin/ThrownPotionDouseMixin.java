// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractCandleBlock;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * ADR-045: a thrown water bottle puts out fire, a candle or a campfire ({@code
 * EntityChangeBlockEvent}), as on Paper.
 */
@Mixin(value = ThrownPotion.class, priority = ProtectionMixinPriority.VALUE)
abstract class ThrownPotionDouseMixin {

    /**
     * Target: {@code dowseFire}, once per block the water reaches. Reason: a refusal leaves that
     * block burning; the fire is removed without drops, so no drop or destroy protection stops it.
     */
    @WrapMethod(method = "dowseFire(Lnet/minecraft/core/BlockPos;)V", require = 1)
    private void eris$dowse(BlockPos pos, Operation<Void> original) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.change();
        if (handler == null || !eris$refused(handler, pos)) {
            original.call(pos);
        }
    }

    @Unique
    private boolean eris$refused(EntityWorldMixinSupport.Handler handler, BlockPos pos) {
        ThrownPotion self = (ThrownPotion) (Object) this;
        Level level = self.level();
        BlockState state = level.getBlockState(pos);
        BlockState out;
        if (state.is(BlockTags.FIRE)) {
            out = state.getFluidState().createLegacyBlock();
        } else if (AbstractCandleBlock.isLit(state) || CampfireBlock.isLitCampfire(state)) {
            out = state.setValue(BlockStateProperties.LIT, false);
        } else {
            return false;
        }
        return EntityWorldMixinSupport.changeRefused(handler, level, self, pos, out);
    }
}
