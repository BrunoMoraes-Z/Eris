// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.BreakDoorGoal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-045: the wither and the mod mobs that ask NeoForge before they destroy a block ({@code
 * EntityChangeBlockEvent}). The hook is on the value the hook method returns, after every listener.
 * The callers that have no matching Paper event are left out: the ender dragon, air (the wither
 * asks about it too, and nothing would change) and a door of a mob with a {@code BreakDoorGoal},
 * which asks when it starts and is reported when it finishes.
 */
@Mixin(value = EventHooks.class, priority = ProtectionMixinPriority.VALUE)
abstract class EntityDestroyBlockMixin {

    /**
     * Target: the return of {@code EventHooks#onEntityDestroyBlock}. Reason: a refusal answers
     * false, as a mod's cancel would.
     */
    @ModifyReturnValue(
            method =
                    "onEntityDestroyBlock(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z",
            at = @At("RETURN"),
            require = 1)
    private static boolean eris$entityDestroy(
            boolean allowed, LivingEntity entity, BlockPos pos, BlockState state) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.change();
        if (handler == null
                || !allowed
                || state.isAir()
                || entity instanceof EnderDragon
                || eris$reportedAsDoor(entity, state)) {
            return allowed;
        }
        return !EntityWorldMixinSupport.removalRefused(handler, entity.level(), entity, pos, state);
    }

    @Unique
    private static boolean eris$reportedAsDoor(LivingEntity entity, BlockState state) {
        if (!(state.getBlock() instanceof DoorBlock) || !(entity instanceof Mob mob)) {
            return false;
        }
        for (WrappedGoal goal : mob.goalSelector.getAvailableGoals()) {
            if (goal.getGoal() instanceof BreakDoorGoal) {
                return true;
            }
        }
        return false;
    }
}
