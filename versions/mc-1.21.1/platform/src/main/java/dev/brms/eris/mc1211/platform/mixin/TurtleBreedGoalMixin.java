// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import dev.brms.eris.mc1211.platform.AnimalMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.ai.goal.BreedGoal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** ADR-071 track E1: a turtle's eggs. */
@Mixin(
        targets = "net.minecraft.world.entity.animal.Turtle$TurtleBreedGoal",
        priority = ProtectionMixinPriority.VALUE)
abstract class TurtleBreedGoalMixin extends BreedGoal {

    TurtleBreedGoalMixin(Animal animal) {
        super(animal, 1.0D);
    }

    /**
     * Target: the head of {@code TurtleBreedGoal#breed}. Reason: {@code EntityFertilizeEggEvent}
     * before statistics, ages and the egg; a refusal ends the parents' love only, as on Paper.
     */
    @Inject(method = "breed()V", at = @At("HEAD"), cancellable = true, require = 1)
    private void eris$fertilize(CallbackInfo ci, @Share("eris$experience") LocalIntRef experience) {
        AnimalMixinSupport.Handler handler = AnimalMixinSupport.fertilize();
        if (handler == null) {
            return;
        }
        int answer = handler.fertilize(animal, partner);
        if (answer == AnimalMixinSupport.REFUSED) {
            ci.cancel();
            return;
        }
        experience.set(answer + 1);
    }

    /** Target: the experience orb of the goal. Reason: the amount a plugin set. */
    @WrapOperation(
            method = "breed()V",
            at =
                    @At(
                            value = "NEW",
                            target =
                                    "(Lnet/minecraft/world/level/Level;DDDI)Lnet/minecraft/world/entity/ExperienceOrb;"),
            require = 1)
    private ExperienceOrb eris$orb(
            Level world,
            double x,
            double y,
            double z,
            int value,
            Operation<ExperienceOrb> original,
            @Share("eris$experience") LocalIntRef experience) {
        int noted = experience.get();
        return original.call(world, x, y, z, noted == 0 ? value : noted - 1);
    }

    /** Target: that orb joining the world. Reason: no experience, no orb. */
    @WrapOperation(
            method = "breed()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$addOrb(
            Level world,
            Entity orb,
            Operation<Boolean> original,
            @Share("eris$experience") LocalIntRef experience) {
        return experience.get() != 1 && original.call(world, orb);
    }
}
