// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityCategory;
import dev.brms.eris.bridge.EntityKind;
import dev.brms.eris.bridge.HorseBridge;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.animal.camel.Camel;
import net.minecraft.world.entity.animal.horse.AbstractChestedHorse;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.animal.horse.Donkey;
import net.minecraft.world.entity.animal.horse.Llama;
import net.minecraft.world.entity.animal.horse.Mule;
import net.minecraft.world.entity.animal.horse.SkeletonHorse;
import net.minecraft.world.entity.animal.horse.ZombieHorse;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.npc.InventoryCarrier;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.entity.vehicle.ChestBoat;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.entity.vehicle.VehicleEntity;

/**
 * The per-class answers of {@code EntityBridge#category}, {@code #tameable} (ADR-025 decision 3),
 * {@code #entityKind}, {@code #raider} (ADR-070 Amendment A) and {@code HorseBridge#breed} (ADR-057
 * sections 7 and 8), computed once per game class. {@link ClassValue} is the JDK's own per-class
 * cache: no reflection on game internals, no map to leak classes of an unloaded mod.
 */
final class EntityTraits {

    /** The answers for one game class. */
    record Traits(
            EntityCategory category,
            boolean tameable,
            EntityKind kind,
            HorseBridge.Breed breed,
            boolean container,
            boolean raider,
            boolean orb,
            Mobs mobs) {}

    /**
     * Which of the mob views (ADR-071 "Mob data") a class has. {@code carrier} is the {@code
     * InventoryCarrier} interface, so it also covers a mod's own mob.
     */
    record Mobs(
            boolean slime,
            boolean sheep,
            boolean shulker,
            boolean piglin,
            boolean dragon,
            boolean carrier) {}

    private static final ClassValue<Traits> TRAITS =
            new ClassValue<>() {
                @Override
                protected Traits computeValue(Class<?> type) {
                    return new Traits(
                            categoryOf(type),
                            tameableOf(type),
                            kindOf(type),
                            breedOf(type),
                            ContainerEntity.class.isAssignableFrom(type),
                            Raider.class.isAssignableFrom(type),
                            ExperienceOrb.class.isAssignableFrom(type),
                            new Mobs(
                                    Slime.class.isAssignableFrom(type),
                                    Sheep.class.isAssignableFrom(type),
                                    Shulker.class.isAssignableFrom(type),
                                    AbstractPiglin.class.isAssignableFrom(type),
                                    EnderDragon.class.isAssignableFrom(type),
                                    InventoryCarrier.class.isAssignableFrom(type)));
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
        // Carts and boats are VehicleEntity too: the last test takes what is left (ADR-062).
        if (AbstractMinecart.class.isAssignableFrom(type)) {
            return EntityKind.MINECART;
        }
        if (ChestBoat.class.isAssignableFrom(type)) {
            return EntityKind.CHEST_BOAT;
        }
        if (Boat.class.isAssignableFrom(type)) {
            return EntityKind.BOAT;
        }
        if (VehicleEntity.class.isAssignableFrom(type)) {
            return EntityKind.VEHICLE;
        }
        return EntityKind.OTHER;
    }

    /** The nearest vanilla class of a horse, or {@code null} when the class is not one. */
    static HorseBridge.Breed breedOf(Class<?> type) {
        if (!AbstractHorse.class.isAssignableFrom(type)) {
            return null;
        }
        if (Camel.class.isAssignableFrom(type)) {
            return HorseBridge.Breed.CAMEL;
        }
        if (Llama.class.isAssignableFrom(type)) {
            return HorseBridge.Breed.LLAMA;
        }
        if (Mule.class.isAssignableFrom(type)) {
            return HorseBridge.Breed.MULE;
        }
        if (Donkey.class.isAssignableFrom(type)
                || AbstractChestedHorse.class.isAssignableFrom(type)) {
            return HorseBridge.Breed.DONKEY;
        }
        if (SkeletonHorse.class.isAssignableFrom(type)) {
            return HorseBridge.Breed.SKELETON_HORSE;
        }
        if (ZombieHorse.class.isAssignableFrom(type)) {
            return HorseBridge.Breed.ZOMBIE_HORSE;
        }
        return HorseBridge.Breed.HORSE;
    }

    static boolean tameableOf(Class<?> type) {
        return TamableAnimal.class.isAssignableFrom(type)
                || AbstractHorse.class.isAssignableFrom(type)
                || (OwnableEntity.class.isAssignableFrom(type)
                        && Animal.class.isAssignableFrom(type));
    }
}
