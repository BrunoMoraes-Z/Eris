// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityCategory;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.projectile.Projectile;

/**
 * The per-class answers of {@code EntityBridge#category} and {@code #tameable} (ADR-025 decision
 * 3), computed once per game class. {@link ClassValue} is the JDK's own per-class cache: no
 * reflection on game internals, no map to leak classes of an unloaded mod.
 */
final class EntityTraits {

    /** Both answers for one game class. */
    record Traits(EntityCategory category, boolean tameable) {}

    private static final ClassValue<Traits> TRAITS =
            new ClassValue<>() {
                @Override
                protected Traits computeValue(Class<?> type) {
                    return new Traits(categoryOf(type), tameableOf(type));
                }
            };

    private EntityTraits() {}

    static Traits of(Class<? extends Entity> type) {
        return TRAITS.get(type);
    }

    /**
     * The order the ADR fixes: {@code Animal}, then the {@code Monster} class (never the {@code
     * Enemy} marker: slimes, ghasts and phantoms implement it but are plain {@code Mob} in Bukkit),
     * then {@code PathfinderMob}, {@code Mob}, {@code Projectile}.
     */
    static EntityCategory categoryOf(Class<?> type) {
        if (Animal.class.isAssignableFrom(type)) {
            return EntityCategory.ANIMAL;
        }
        if (Monster.class.isAssignableFrom(type)) {
            return EntityCategory.MONSTER;
        }
        if (PathfinderMob.class.isAssignableFrom(type)) {
            return EntityCategory.CREATURE;
        }
        if (Mob.class.isAssignableFrom(type)) {
            return EntityCategory.MOB;
        }
        if (Projectile.class.isAssignableFrom(type)) {
            return EntityCategory.PROJECTILE;
        }
        return EntityCategory.OTHER;
    }

    static boolean tameableOf(Class<?> type) {
        return TamableAnimal.class.isAssignableFrom(type)
                || AbstractHorse.class.isAssignableFrom(type)
                || (OwnableEntity.class.isAssignableFrom(type)
                        && Animal.class.isAssignableFrom(type));
    }
}
