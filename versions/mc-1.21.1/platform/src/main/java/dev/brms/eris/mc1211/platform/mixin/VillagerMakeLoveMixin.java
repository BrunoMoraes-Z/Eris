// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.mc1211.platform.AnimalMixinSupport;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.ai.behavior.VillagerMakeLove;
import net.minecraft.world.entity.npc.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-071 track E1: a villager child. NeoForge raises no event of its own for one. */
@Mixin(value = VillagerMakeLove.class, priority = ProtectionMixinPriority.VALUE)
abstract class VillagerMakeLoveMixin {

    /**
     * Target: the child {@code VillagerMakeLove#breed} makes. Reason: {@code EntityBreedEvent}
     * before the parents' age; a refusal answers no child, so the game frees the bed. The child is
     * placed before the question, as on Paper.
     */
    @WrapOperation(
            method =
                    "breed(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/npc/Villager;Lnet/minecraft/world/entity/npc/Villager;)Ljava/util/Optional;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/npc/Villager;getBreedOffspring(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/AgeableMob;)Lnet/minecraft/world/entity/npc/Villager;"),
            require = 1)
    private Villager eris$birth(
            Villager mother,
            ServerLevel level,
            AgeableMob other,
            Operation<Villager> original,
            @Local(argsOnly = true, ordinal = 1) Villager father,
            @Share("eris$child") LocalRef<Villager> asked) {
        Villager child = original.call(mother, level, other);
        AnimalMixinSupport.Handler handler = AnimalMixinSupport.breed();
        if (child == null || handler == null) {
            return child;
        }
        child.setAge(-24000);
        child.moveTo(mother.getX(), mother.getY(), mother.getZ(), 0.0F, 0.0F);
        if (!handler.villagerBreed(child, mother, father)) {
            return null;
        }
        asked.set(child);
        return child;
    }

    /** Target: the ages set afterwards. Reason: the age a plugin gave the child stays. */
    @WrapWithCondition(
            method =
                    "breed(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/npc/Villager;Lnet/minecraft/world/entity/npc/Villager;)Ljava/util/Optional;",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/npc/Villager;setAge(I)V"),
            require = 3)
    private boolean eris$age(
            Villager villager, int age, @Share("eris$child") LocalRef<Villager> asked) {
        return villager != asked.get();
    }

    /** Target: the child's place afterwards. Reason: a plugin's own place stays. */
    @WrapWithCondition(
            method =
                    "breed(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/npc/Villager;Lnet/minecraft/world/entity/npc/Villager;)Ljava/util/Optional;",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/npc/Villager;moveTo(DDDFF)V"),
            require = 1)
    private boolean eris$place(
            Villager villager,
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            @Share("eris$child") LocalRef<Villager> asked) {
        return villager != asked.get();
    }
}
