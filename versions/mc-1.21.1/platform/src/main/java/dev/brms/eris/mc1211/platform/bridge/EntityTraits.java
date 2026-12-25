// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityCategory;
import dev.brms.eris.bridge.EntityKind;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.camel.Camel;
import net.minecraft.world.entity.animal.horse.AbstractChestedHorse;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.vehicle.AbstractMinecart;

/**
 * The per-class answers of {@code EntityBridge#category}, {@code #tameable} (ADR-025 decision 3)
 * and {@code #entityKind} (ADR-057 section 7), computed once per game class. {@link ClassValue} is
 * the JDK's own per-class cache: no reflection on game internals, no map to leak classes of an
 * unloaded mod.
 */
final class EntityTraits {

    /** The answers for one game class. */
    record Traits(EntityCategory category, boolean tameable, EntityKind kind) {}

    private static final ClassValue<Traits> TRAITS =
            new ClassValue<>() {
                @Override
                protected Traits computeValue(Class<?> type) {
                    return new Traits(categoryOf(type), tameableOf(type), kindOf(type));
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

    /**
     * The chested horses (donkey, mule, llama) and the camel are horses to the game but not members
     * of Paper's {@code HORSES}, hence the two horse kinds.
     */
    static EntityKind kindOf(Class<?> type) {
        if (AbstractHorse.class.isAssignableFrom(type)) {
            return AbstractChestedHorse.class.isAssignableFrom(type)
                            || Camel.class.isAssignableFrom(type)
                    ? EntityKind.HORSE_RELATIVE
                    : EntityKind.HORSE;
        }
        if (AbstractMinecart.class.isAssignableFrom(type)) {
            return EntityKind.MINECART;
        }
        return EntityKind.OTHER;
    }

    static boolean tameableOf(Class<?> type) {
        return TamableAnimal.class.isAssignableFrom(type)
                || AbstractHorse.class.isAssignableFrom(type)
                || (OwnableEntity.class.isAssignableFrom(type)
                        && Animal.class.isAssignableFrom(type));
    }
}
