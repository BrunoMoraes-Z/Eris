// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.CommonHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-045: an entity tramples farmland. Read from the value the NeoForge hook method returns, after
 * the game's roll, the griefing rule and every listener: first the use ({@code
 * EntityInteractEvent}, or {@code PlayerInteractEvent} with {@code PHYSICAL}), then, only when that
 * was allowed, the change ({@code EntityChangeBlockEvent}), as on Paper.
 */
@Mixin(value = CommonHooks.class, priority = ProtectionMixinPriority.VALUE)
abstract class FarmlandTrampleMixin {

    /**
     * Target: the return of {@code CommonHooks#onFarmlandTrample}. Reason: a refusal answers false
     * and the farmland stays. Mod farmland that asks the same method is covered.
     */
    @ModifyReturnValue(
            method =
                    "onFarmlandTrample(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;FLnet/minecraft/world/entity/Entity;)Z",
            at = @At("RETURN"),
            require = 1)
    private static boolean eris$trample(
            boolean allowed,
            Level level,
            BlockPos pos,
            BlockState state,
            float fallDistance,
            Entity entity) {
        EntityWorldMixinSupport.Handler use = EntityWorldMixinSupport.use();
        EntityWorldMixinSupport.Handler change = EntityWorldMixinSupport.change();
        if (!allowed || (use == null && change == null)) {
            return allowed;
        }
        if (use != null && EntityWorldMixinSupport.useRefused(use, level, entity, pos)) {
            return false;
        }
        return change == null
                || !EntityWorldMixinSupport.changeRefused(change, level, entity, pos, state);
    }
}
