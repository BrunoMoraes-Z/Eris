// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.bridge.TntPrime;
import dev.brms.eris.mc1211.platform.BlockActionMixinSupport;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 B6: an explosion reaching TNT ({@code TNTPrimeEvent}). Asked before the block is removed,
 * with both causes; a refusal of either leaves the block (Paper drops it for Paper's event alone),
 * and the client, which removed it with the explosion, is sent the block again.
 */
@Mixin(value = Explosion.class, priority = ProtectionMixinPriority.VALUE)
abstract class ExplosionTntMixin {

    /** Target: the {@code onExplosionHit} of each block in {@code finalizeExplosion}. */
    @WrapWithCondition(
            method = "finalizeExplosion",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/state/BlockState;onExplosionHit(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/Explosion;Ljava/util/function/BiConsumer;)V"),
            require = 1)
    private boolean eris$tnt(
            BlockState state,
            Level level,
            BlockPos pos,
            Explosion explosion,
            BiConsumer<ItemStack, BlockPos> drops) {
        if (BlockActionMixinSupport.tnt() == null
                || !(state.getBlock() instanceof TntBlock)
                || explosion.getBlockInteraction() == Explosion.BlockInteraction.TRIGGER_BLOCK) {
            return true;
        }
        var source = explosion.getDirectSourceEntity();
        if (!BlockActionMixinSupport.tntRefused(
                level,
                pos,
                TntPrime.Cause.EXPLOSION,
                TntPrime.Reason.EXPLOSION,
                source,
                source == null ? BlockPos.containing(explosion.center()) : null)) {
            return true;
        }
        level.sendBlockUpdated(pos, Blocks.AIR.defaultBlockState(), level.getBlockState(pos), 3);
        return false;
    }
}
