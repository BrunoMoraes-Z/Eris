// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import dev.brms.eris.mc1211.platform.AnimalMixinSupport;
import dev.brms.eris.mc1211.platform.SpawnTypeCarrier;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.goal.BreedGoal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Fox;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** ADR-071 track E1: a fox cub. */
@Mixin(
        targets = "net.minecraft.world.entity.animal.Fox$FoxBreedGoal",
        priority = ProtectionMixinPriority.VALUE)
abstract class FoxBreedGoalMixin extends BreedGoal {

    FoxBreedGoalMixin(Animal animal) {
        super(animal, 1.0D);
    }

    /**
     * Target: the first thing {@code FoxBreedGoal#breed} does with a cub, after NeoForge's {@code
     * BabyEntitySpawnEvent}. Reason: {@code EntityBreedEvent}; a refusal leaves the parents in love
     * and adds no cub, as on Paper. The cub is placed before the question.
     */
    @Inject(
            method = "breed()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/animal/Animal;getLoveCause()Lnet/minecraft/server/level/ServerPlayer;",
                            ordinal = 0),
            cancellable = true,
            require = 1)
    private void eris$birth(
            CallbackInfo ci,
            @Local Fox cub,
            @Share("eris$asked") LocalBooleanRef asked,
            @Share("eris$experience") LocalIntRef experience) {
        AnimalMixinSupport.Handler handler = AnimalMixinSupport.breed();
        if (handler == null) {
            return;
        }
        cub.setAge(-24000);
        cub.moveTo(animal.getX(), animal.getY(), animal.getZ(), 0.0F, 0.0F);
        // As Paper, the breeder of a fox cub is the one of the first parent only.
        ServerPlayer breeder = animal.getLoveCause();
        // As Paper, the cub trusts the breeders when the event comes, and a handler has the last
        // word: the game's own grant below is skipped.
        ServerPlayer other = partner.getLoveCause();
        if (breeder != null) {
            ((FoxTrustAccess) cub).eris$trust(breeder.getUUID());
        }
        if (other != null && other != breeder) {
            ((FoxTrustAccess) cub).eris$trust(other.getUUID());
        }
        int answer = handler.breed(cub, animal, partner, breeder);
        if (answer == AnimalMixinSupport.REFUSED) {
            ci.cancel();
            return;
        }
        asked.set(true);
        experience.set(answer + 1);
    }

    /** Target: the trust the game gives the cub. Reason: it was given before the question. */
    @WrapWithCondition(
            method = "breed()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/animal/Fox;addTrustedUUID(Ljava/util/UUID;)V"),
            require = 2)
    private boolean eris$trusted(Fox cub, UUID player, @Share("eris$asked") LocalBooleanRef asked) {
        return !asked.get();
    }

    /** Target: the cub's age after the question. Reason: a plugin's own age stays. */
    @WrapWithCondition(
            method = "breed()V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/animal/Fox;setAge(I)V"),
            require = 1)
    private boolean eris$age(Fox cub, int age, @Share("eris$asked") LocalBooleanRef asked) {
        return !asked.get();
    }

    /** Target: the cub's place after the question. Reason: a plugin's own place stays. */
    @WrapWithCondition(
            method = "breed()V",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/animal/Fox;moveTo(DDDFF)V"),
            require = 1)
    private boolean eris$place(
            Fox cub,
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            @Share("eris$asked") LocalBooleanRef asked) {
        return !asked.get();
    }

    /** Target: the cub joining the world. Reason: it says why it spawns. */
    @WrapOperation(
            method = "breed()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;addFreshEntityWithPassengers(Lnet/minecraft/world/entity/Entity;)V"),
            require = 1)
    private void eris$addCub(ServerLevel world, Entity cub, Operation<Void> original) {
        if (cub instanceof SpawnTypeCarrier carrier) {
            carrier.eris$spawnedAs(MobSpawnType.BREEDING);
        }
        original.call(world, cub);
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
