// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.EntityWorldMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.MoveToBlockGoal;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CarrotBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-045: a rabbit eats carrots ({@code EntityChangeBlockEvent}). */
@Mixin(
        targets = "net.minecraft.world.entity.animal.Rabbit$RaidGardenGoal",
        priority = ProtectionMixinPriority.VALUE)
abstract class RabbitRaidGardenMixin extends MoveToBlockGoal {

    private RabbitRaidGardenMixin(PathfinderMob mob) {
        super(mob, 1.0, 1);
    }

    /**
     * Target: the read of {@code canRaid} in {@code RaidGardenGoal#tick}. Reason: the game's last
     * test before it takes a bite; a refusal ends the goal.
     */
    @ModifyExpressionValue(
            method = "tick()V",
            at =
                    @At(
                            value = "FIELD",
                            target =
                                    "Lnet/minecraft/world/entity/animal/Rabbit$RaidGardenGoal;canRaid:Z",
                            opcode = Opcodes.GETFIELD),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$rabbitBite(boolean canRaid, @Local BlockPos pos, @Local BlockState state) {
        EntityWorldMixinSupport.Handler handler = EntityWorldMixinSupport.change();
        if (handler == null || !canRaid || !(state.getBlock() instanceof CarrotBlock)) {
            return canRaid;
        }
        int age = state.getValue(CarrotBlock.AGE);
        return !EntityWorldMixinSupport.changeRefused(
                handler,
                mob.level(),
                mob,
                pos,
                age == 0
                        ? Blocks.AIR.defaultBlockState()
                        : state.setValue(CarrotBlock.AGE, age - 1));
    }
}
