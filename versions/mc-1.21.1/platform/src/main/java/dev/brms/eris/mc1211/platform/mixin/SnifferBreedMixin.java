// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.AnimalMixinSupport;
import dev.brms.eris.mc1211.platform.BreedingAnimal;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.sniffer.Sniffer;
import org.spongepowered.asm.mixin.Mixin;

/** ADR-071 track E1: the eggs of a sniffer. */
@Mixin(value = Sniffer.class, priority = ProtectionMixinPriority.VALUE)
abstract class SnifferBreedMixin {

    /**
     * Target: {@code Sniffer#spawnChildFromBreeding}. Reason: {@code EntityFertilizeEggEvent}
     * before anything; a refusal ends the parents' love and changes nothing else, as on Paper.
     */
    @WrapMethod(
            method =
                    "spawnChildFromBreeding(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/animal/Animal;)V",
            require = 1)
    private void eris$fertilize(ServerLevel level, Animal partner, Operation<Void> original) {
        AnimalMixinSupport.Handler handler = AnimalMixinSupport.fertilize();
        if (handler == null) {
            original.call(level, partner);
            return;
        }
        Animal self = (Animal) (Object) this;
        int experience = handler.fertilize(self, partner);
        if (experience == AnimalMixinSupport.REFUSED) {
            return;
        }
        BreedingAnimal mother = (BreedingAnimal) self;
        int before = mother.eris$birthExperience();
        mother.eris$birthExperience(experience + 1);
        try {
            original.call(level, partner);
        } finally {
            mother.eris$birthExperience(before);
        }
    }
}
