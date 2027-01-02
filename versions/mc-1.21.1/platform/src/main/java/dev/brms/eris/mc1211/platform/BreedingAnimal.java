// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.world.item.ItemStack;

/** What {@code AnimalBreedingMixin} keeps on an animal (ADR-071 track E1). */
public interface BreedingAnimal {

    /** A copy of the food that last put the animal in love, or null. Not saved, as on Paper. */
    ItemStack eris$breedItem();

    void eris$keepFood(ItemStack food);

    /** The love answer a feeding site got, as {@link AnimalMixinSupport#encodeLove}; 0 none. */
    void eris$answerLove(int encoded);

    /** The experience of the birth in progress plus one; 0 leaves the game's roll. */
    void eris$birthExperience(int encoded);

    int eris$birthExperience();
}
