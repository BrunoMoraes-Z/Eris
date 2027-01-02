// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.craftbukkit;

import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.mc1211.paper.CraftFacade;
import dev.brms.eris.mc1211.paper.EntityShape;
import dev.brms.eris.mc1211.paper.ErisChunk;
import dev.brms.eris.mc1211.paper.ErisInventory;
import dev.brms.eris.mc1211.paper.ErisItemStack;
import dev.brms.eris.mc1211.paper.ErisPlayerInventory;
import dev.brms.eris.mc1211.paper.ErisServer;
import dev.brms.eris.mc1211.paper.ErisWorld;
import net.minecraft.server.MinecraftServer;
import org.bukkit.craftbukkit.CraftChunk;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftAgeable;
import org.bukkit.craftbukkit.entity.CraftAgeableMonster;
import org.bukkit.craftbukkit.entity.CraftAnimals;
import org.bukkit.craftbukkit.entity.CraftCreature;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.craftbukkit.entity.CraftLivingEntity;
import org.bukkit.craftbukkit.entity.CraftMob;
import org.bukkit.craftbukkit.entity.CraftMonster;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.entity.CraftProjectile;
import org.bukkit.craftbukkit.entity.CraftTameable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

/**
 * The service the Paper binding finds on the facade loader (ADR-012): the factory of the Craft*
 * classes. The binding calls it instead of creating the plain Eris objects, so {@code instanceof
 * CraftPlayer} and {@code instanceof CraftEntity} hold and there is still one wrapper per live
 * player, world and entity.
 */
public final class CraftFacadeImpl implements CraftFacade {

    /** Called by {@code ServiceLoader}. */
    public CraftFacadeImpl() {}

    @Override
    public ErisServer newServer(GameBridge bridge, Object serverHandle) {
        return new CraftServer(bridge, this, (MinecraftServer) serverHandle);
    }

    @Override
    public Player newPlayer(ErisServer server, PlayerBridge player) {
        return new CraftPlayer((CraftServer) server, player);
    }

    @Override
    public ErisWorld newWorld(ErisServer server, WorldBridge world) {
        return new CraftWorld(server, world);
    }

    @Override
    public ErisChunk newChunk(ErisServer server, ChunkBridge chunk) {
        return new CraftChunk(server, chunk);
    }

    @Override
    public Entity newEntity(ErisServer server, EntityBridge entity, EntityShape shape) {
        CraftServer craft = (CraftServer) server;
        String key = exactKey(entity);
        if ("minecraft:small_fireball".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftSmallFireball(craft, entity);
        }
        if ("minecraft:fireball".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftLargeFireball(craft, entity);
        }
        if ("minecraft:dragon_fireball".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftDragonFireball(craft, entity);
        }
        if ("minecraft:hopper_minecart".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftMinecartHopper(craft, entity);
        }
        if ("minecraft:chest_minecart".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftMinecartChest(craft, entity);
        }
        if ("minecraft:tnt_minecart".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftMinecartTNT(craft, entity);
        }
        if ("minecraft:item_frame".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftItemFrame(craft, entity);
        }
        if ("minecraft:glow_item_frame".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftGlowItemFrame(craft, entity);
        }
        if ("minecraft:experience_orb".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftExperienceOrb(craft, entity);
        }
        if (entity instanceof dev.brms.eris.bridge.FishingHookBridge bobber) {
            return new org.bukkit.craftbukkit.entity.CraftFishHook(craft, bobber);
        }
        if ("minecraft:painting".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftPainting(craft, entity);
        }
        if ("minecraft:leash_knot".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftLeash(craft, entity);
        }
        if ("minecraft:end_crystal".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftEnderCrystal(craft, entity);
        }
        if ("minecraft:tnt".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftTNTPrimed(craft, entity);
        }
        if ("minecraft:egg".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftEgg(craft, entity);
        }
        if ("minecraft:arrow".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftArrow(craft, entity);
        }
        if ("minecraft:spectral_arrow".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftSpectralArrow(craft, entity);
        }
        if ("minecraft:trident".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftTrident(craft, entity);
        }
        if ("minecraft:snowball".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftSnowball(craft, entity);
        }
        if ("minecraft:ender_pearl".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftEnderPearl(craft, entity);
        }
        if ("minecraft:area_effect_cloud".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftAreaEffectCloud(craft, entity);
        }
        if ("minecraft:potion".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftThrownPotion(craft, entity);
        }
        if ("minecraft:experience_bottle".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftThrownExpBottle(craft, entity);
        }
        if ("minecraft:firework_rocket".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftFirework(craft, entity);
        }
        if ("minecraft:falling_block".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftFallingBlock(craft, entity);
        }
        if (shape == EntityShape.MINECART) {
            return new org.bukkit.craftbukkit.entity.CraftMinecart(craft, entity);
        }
        if (shape == EntityShape.BOAT) {
            return new org.bukkit.craftbukkit.entity.CraftBoat(craft, entity);
        }
        if (shape == EntityShape.CHEST_BOAT) {
            return new org.bukkit.craftbukkit.entity.CraftChestBoat(craft, entity);
        }
        if (shape == EntityShape.VEHICLE) {
            return new org.bukkit.craftbukkit.entity.CraftVehicle(craft, entity);
        }
        return shape == EntityShape.PROJECTILE
                ? new CraftProjectile(craft, entity)
                : new CraftEntity(craft, entity);
    }

    @Override
    public LivingEntity newLivingEntity(
            ErisServer server, LivingEntityBridge entity, EntityShape shape) {
        CraftServer craft = (CraftServer) server;
        String key = exactKey(entity);
        if ("minecraft:armor_stand".equals(key)) {
            return new org.bukkit.craftbukkit.entity.CraftArmorStand(craft, entity);
        }
        LivingEntity typed = newTypedEntity(server, entity, key);
        if (typed != null) {
            return typed;
        }
        return switch (shape) {
            case ABSTRACT_HORSE ->
                    new org.bukkit.craftbukkit.entity.CraftAbstractHorse(craft, entity);
            case TAMEABLE -> new CraftTameable(craft, entity);
            case ANIMALS -> new CraftAnimals(craft, entity);
            case MONSTER -> new CraftMonster(craft, entity);
            case RAIDER -> new org.bukkit.craftbukkit.entity.CraftRaider(craft, entity);
            case CREATURE -> new CraftCreature(craft, entity);
            case AGEABLE_MONSTER -> new CraftAgeableMonster(craft, entity);
            case AGEABLE_CREATURE -> new CraftAgeable(craft, entity);
            case MOB -> new CraftMob(craft, entity);
            default -> new CraftLivingEntity(craft, entity);
        };
    }

    @Override
    public org.bukkit.entity.Egg newEgg(ErisServer server, EntityBridge entity) {
        return new org.bukkit.craftbukkit.entity.CraftEgg((CraftServer) server, entity);
    }

    @Override
    public LivingEntity newTypedEntity(
            ErisServer server, LivingEntityBridge entity, String typeKey) {
        CraftServer craft = (CraftServer) server;
        return switch (typeKey) {
            case "minecraft:pig" -> new org.bukkit.craftbukkit.entity.CraftPig(craft, entity);
            case "minecraft:slime" -> new org.bukkit.craftbukkit.entity.CraftSlime(craft, entity);
            case "minecraft:magma_cube" ->
                    new org.bukkit.craftbukkit.entity.CraftMagmaCube(craft, entity);
            case "minecraft:turtle" -> new org.bukkit.craftbukkit.entity.CraftTurtle(craft, entity);
            case "minecraft:witch" -> new org.bukkit.craftbukkit.entity.CraftWitch(craft, entity);
            case "minecraft:warden" -> new org.bukkit.craftbukkit.entity.CraftWarden(craft, entity);
            case "minecraft:piglin" -> new org.bukkit.craftbukkit.entity.CraftPiglin(craft, entity);
            case "minecraft:ender_dragon" ->
                    new org.bukkit.craftbukkit.entity.CraftEnderDragon(craft, entity);
            case "minecraft:sheep" -> new org.bukkit.craftbukkit.entity.CraftSheep(craft, entity);
            case "minecraft:strider" ->
                    new org.bukkit.craftbukkit.entity.CraftStrider(craft, entity);
            case "minecraft:shulker" ->
                    new org.bukkit.craftbukkit.entity.CraftShulker(craft, entity);
            case "minecraft:elder_guardian" ->
                    new org.bukkit.craftbukkit.entity.CraftElderGuardian(craft, entity);
            case "minecraft:bat" -> new org.bukkit.craftbukkit.entity.CraftBat(craft, entity);
            case "minecraft:evoker" -> new org.bukkit.craftbukkit.entity.CraftEvoker(craft, entity);
            case "minecraft:illusioner" ->
                    new org.bukkit.craftbukkit.entity.CraftIllusioner(craft, entity);
            case "minecraft:skeleton_horse" ->
                    new org.bukkit.craftbukkit.entity.CraftSkeletonHorse(craft, entity);
            case "minecraft:creeper" ->
                    new org.bukkit.craftbukkit.entity.CraftCreeper(craft, entity);
            case "minecraft:zombified_piglin" ->
                    new org.bukkit.craftbukkit.entity.CraftPigZombie(craft, entity);
            case "minecraft:enderman" ->
                    new org.bukkit.craftbukkit.entity.CraftEnderman(craft, entity);
            case "minecraft:snow_golem" ->
                    new org.bukkit.craftbukkit.entity.CraftSnowman(craft, entity);
            case "minecraft:wither" -> new org.bukkit.craftbukkit.entity.CraftWither(craft, entity);
            case "minecraft:villager" ->
                    new org.bukkit.craftbukkit.entity.CraftVillager(craft, entity);
            case "minecraft:wandering_trader" ->
                    new org.bukkit.craftbukkit.entity.CraftWanderingTrader(craft, entity);
            case "minecraft:cod" -> new org.bukkit.craftbukkit.entity.CraftCod(craft, entity);
            case "minecraft:salmon" -> new org.bukkit.craftbukkit.entity.CraftSalmon(craft, entity);
            case "minecraft:tropical_fish" ->
                    new org.bukkit.craftbukkit.entity.CraftTropicalFish(craft, entity);
            case "minecraft:pufferfish" ->
                    new org.bukkit.craftbukkit.entity.CraftPufferFish(craft, entity);
            case "minecraft:tadpole" ->
                    new org.bukkit.craftbukkit.entity.CraftTadpole(craft, entity);
            default -> null;
        };
    }

    /**
     * The entity's type key, or "" when its game object is not of the class that type's wrapper
     * types {@code getHandle()} with: the type of an entity is what its {@code getType()} says, and
     * a mod may build a class of its own with a vanilla type. Such an entity gets its shape's
     * wrapper.
     */
    private static String exactKey(EntityBridge entity) {
        String key = entity.typeKey();
        Class<?> expected = GameClasses.OF_KEY.get(key);
        Object game = expected == null ? null : entity.nativeHandle();
        return game == null || expected.isInstance(game) ? key : "";
    }

    /** Nested so that the map, which names Minecraft classes, loads with its first use. */
    private static final class GameClasses {
        static final java.util.Map<String, Class<?>> OF_KEY =
                java.util.Map.ofEntries(
                        java.util.Map.entry(
                                "minecraft:armor_stand",
                                net.minecraft.world.entity.decoration.ArmorStand.class),
                        java.util.Map.entry(
                                "minecraft:pig", net.minecraft.world.entity.animal.Pig.class),
                        java.util.Map.entry(
                                "minecraft:creeper",
                                net.minecraft.world.entity.monster.Creeper.class),
                        java.util.Map.entry(
                                "minecraft:zombified_piglin",
                                net.minecraft.world.entity.monster.ZombifiedPiglin.class),
                        java.util.Map.entry(
                                "minecraft:enderman",
                                net.minecraft.world.entity.monster.EnderMan.class),
                        java.util.Map.entry(
                                "minecraft:snow_golem",
                                net.minecraft.world.entity.animal.SnowGolem.class),
                        java.util.Map.entry(
                                "minecraft:wither",
                                net.minecraft.world.entity.boss.wither.WitherBoss.class),
                        java.util.Map.entry(
                                "minecraft:villager",
                                net.minecraft.world.entity.npc.Villager.class),
                        java.util.Map.entry(
                                "minecraft:wandering_trader",
                                net.minecraft.world.entity.npc.WanderingTrader.class),
                        java.util.Map.entry(
                                "minecraft:cod", net.minecraft.world.entity.animal.Cod.class),
                        java.util.Map.entry(
                                "minecraft:salmon", net.minecraft.world.entity.animal.Salmon.class),
                        java.util.Map.entry(
                                "minecraft:tropical_fish",
                                net.minecraft.world.entity.animal.TropicalFish.class),
                        java.util.Map.entry(
                                "minecraft:pufferfish",
                                net.minecraft.world.entity.animal.Pufferfish.class),
                        java.util.Map.entry(
                                "minecraft:tadpole",
                                net.minecraft.world.entity.animal.frog.Tadpole.class),
                        java.util.Map.entry(
                                "minecraft:small_fireball",
                                net.minecraft.world.entity.projectile.SmallFireball.class),
                        java.util.Map.entry(
                                "minecraft:fireball",
                                net.minecraft.world.entity.projectile.LargeFireball.class),
                        java.util.Map.entry(
                                "minecraft:hopper_minecart",
                                net.minecraft.world.entity.vehicle.MinecartHopper.class),
                        java.util.Map.entry(
                                "minecraft:chest_minecart",
                                net.minecraft.world.entity.vehicle.AbstractMinecartContainer.class),
                        java.util.Map.entry(
                                "minecraft:tnt_minecart",
                                net.minecraft.world.entity.vehicle.MinecartTNT.class),
                        java.util.Map.entry(
                                "minecraft:item_frame",
                                net.minecraft.world.entity.decoration.ItemFrame.class),
                        java.util.Map.entry(
                                "minecraft:glow_item_frame",
                                net.minecraft.world.entity.decoration.GlowItemFrame.class),
                        java.util.Map.entry(
                                "minecraft:experience_orb",
                                net.minecraft.world.entity.ExperienceOrb.class),
                        java.util.Map.entry(
                                "minecraft:painting",
                                net.minecraft.world.entity.decoration.Painting.class),
                        java.util.Map.entry(
                                "minecraft:leash_knot",
                                net.minecraft.world.entity.decoration.LeashFenceKnotEntity.class),
                        java.util.Map.entry(
                                "minecraft:end_crystal",
                                net.minecraft.world.entity.boss.enderdragon.EndCrystal.class),
                        java.util.Map.entry(
                                "minecraft:tnt", net.minecraft.world.entity.item.PrimedTnt.class),
                        java.util.Map.entry(
                                "minecraft:egg",
                                net.minecraft.world.entity.projectile.ThrownEgg.class),
                        java.util.Map.entry(
                                "minecraft:arrow",
                                net.minecraft.world.entity.projectile.Arrow.class),
                        java.util.Map.entry(
                                "minecraft:spectral_arrow",
                                net.minecraft.world.entity.projectile.SpectralArrow.class),
                        java.util.Map.entry(
                                "minecraft:trident",
                                net.minecraft.world.entity.projectile.ThrownTrident.class),
                        java.util.Map.entry(
                                "minecraft:snowball",
                                net.minecraft.world.entity.projectile.Snowball.class),
                        java.util.Map.entry(
                                "minecraft:ender_pearl",
                                net.minecraft.world.entity.projectile.ThrownEnderpearl.class),
                        java.util.Map.entry(
                                "minecraft:area_effect_cloud",
                                net.minecraft.world.entity.AreaEffectCloud.class),
                        java.util.Map.entry(
                                "minecraft:potion",
                                net.minecraft.world.entity.projectile.ThrownPotion.class),
                        java.util.Map.entry(
                                "minecraft:experience_bottle",
                                net.minecraft.world.entity.projectile.ThrownExperienceBottle.class),
                        java.util.Map.entry(
                                "minecraft:firework_rocket",
                                net.minecraft.world.entity.projectile.FireworkRocketEntity.class),
                        java.util.Map.entry(
                                "minecraft:falling_block",
                                net.minecraft.world.entity.item.FallingBlockEntity.class));
    }

    /** Mirrors {@link #newEntity} and {@link #newLivingEntity}; a test holds them together. */
    @Override
    public Class<?> wrapperClass(String typeKey, EntityShape shape, boolean living) {
        if (living) {
            if ("minecraft:armor_stand".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftArmorStand.class;
            }
            if ("minecraft:pig".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftPig.class;
            }
            if ("minecraft:creeper".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftCreeper.class;
            }
            if ("minecraft:zombified_piglin".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftPigZombie.class;
            }
            if ("minecraft:enderman".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftEnderman.class;
            }
            if ("minecraft:snow_golem".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftSnowman.class;
            }
            if ("minecraft:wither".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftWither.class;
            }
            if ("minecraft:villager".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftVillager.class;
            }
            if ("minecraft:wandering_trader".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftWanderingTrader.class;
            }
            if ("minecraft:cod".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftCod.class;
            }
            if ("minecraft:salmon".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftSalmon.class;
            }
            if ("minecraft:tropical_fish".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftTropicalFish.class;
            }
            if ("minecraft:pufferfish".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftPufferFish.class;
            }
            if ("minecraft:tadpole".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftTadpole.class;
            }
            if ("minecraft:slime".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftSlime.class;
            }
            if ("minecraft:magma_cube".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftMagmaCube.class;
            }
            if ("minecraft:turtle".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftTurtle.class;
            }
            if ("minecraft:witch".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftWitch.class;
            }
            if ("minecraft:warden".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftWarden.class;
            }
            if ("minecraft:piglin".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftPiglin.class;
            }
            if ("minecraft:ender_dragon".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftEnderDragon.class;
            }
            if ("minecraft:sheep".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftSheep.class;
            }
            if ("minecraft:strider".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftStrider.class;
            }
            if ("minecraft:shulker".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftShulker.class;
            }
            if ("minecraft:elder_guardian".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftElderGuardian.class;
            }
            if ("minecraft:bat".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftBat.class;
            }
            if ("minecraft:evoker".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftEvoker.class;
            }
            if ("minecraft:illusioner".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftIllusioner.class;
            }
            if ("minecraft:skeleton_horse".equals(typeKey)) {
                return org.bukkit.craftbukkit.entity.CraftSkeletonHorse.class;
            }
            return switch (shape) {
                case ABSTRACT_HORSE -> org.bukkit.craftbukkit.entity.CraftAbstractHorse.class;
                case TAMEABLE -> CraftTameable.class;
                case ANIMALS -> CraftAnimals.class;
                case MONSTER -> CraftMonster.class;
                case RAIDER -> org.bukkit.craftbukkit.entity.CraftRaider.class;
                case CREATURE -> CraftCreature.class;
                case AGEABLE_MONSTER -> CraftAgeableMonster.class;
                case AGEABLE_CREATURE -> CraftAgeable.class;
                case MOB -> CraftMob.class;
                default -> CraftLivingEntity.class;
            };
        }
        return switch (typeKey) {
            case "minecraft:small_fireball" ->
                    org.bukkit.craftbukkit.entity.CraftSmallFireball.class;
            case "minecraft:fireball" -> org.bukkit.craftbukkit.entity.CraftLargeFireball.class;
            case "minecraft:dragon_fireball" ->
                    org.bukkit.craftbukkit.entity.CraftDragonFireball.class;
            case "minecraft:hopper_minecart" ->
                    org.bukkit.craftbukkit.entity.CraftMinecartHopper.class;
            case "minecraft:chest_minecart" ->
                    org.bukkit.craftbukkit.entity.CraftMinecartChest.class;
            case "minecraft:fishing_bobber" -> org.bukkit.craftbukkit.entity.CraftFishHook.class;
            case "minecraft:tnt_minecart" -> org.bukkit.craftbukkit.entity.CraftMinecartTNT.class;
            case "minecraft:end_crystal" -> org.bukkit.craftbukkit.entity.CraftEnderCrystal.class;
            case "minecraft:tnt" -> org.bukkit.craftbukkit.entity.CraftTNTPrimed.class;
            case "minecraft:egg" -> org.bukkit.craftbukkit.entity.CraftEgg.class;
            case "minecraft:experience_orb" ->
                    org.bukkit.craftbukkit.entity.CraftExperienceOrb.class;
            case "minecraft:arrow" -> org.bukkit.craftbukkit.entity.CraftArrow.class;
            case "minecraft:spectral_arrow" ->
                    org.bukkit.craftbukkit.entity.CraftSpectralArrow.class;
            case "minecraft:trident" -> org.bukkit.craftbukkit.entity.CraftTrident.class;
            case "minecraft:snowball" -> org.bukkit.craftbukkit.entity.CraftSnowball.class;
            case "minecraft:ender_pearl" -> org.bukkit.craftbukkit.entity.CraftEnderPearl.class;
            case "minecraft:area_effect_cloud" ->
                    org.bukkit.craftbukkit.entity.CraftAreaEffectCloud.class;
            case "minecraft:potion" -> org.bukkit.craftbukkit.entity.CraftThrownPotion.class;
            case "minecraft:experience_bottle" ->
                    org.bukkit.craftbukkit.entity.CraftThrownExpBottle.class;
            case "minecraft:firework_rocket" -> org.bukkit.craftbukkit.entity.CraftFirework.class;
            case "minecraft:falling_block" -> org.bukkit.craftbukkit.entity.CraftFallingBlock.class;
            default ->
                    switch (shape) {
                        case MINECART -> org.bukkit.craftbukkit.entity.CraftMinecart.class;
                        case BOAT -> org.bukkit.craftbukkit.entity.CraftBoat.class;
                        case CHEST_BOAT -> org.bukkit.craftbukkit.entity.CraftChestBoat.class;
                        case VEHICLE -> org.bukkit.craftbukkit.entity.CraftVehicle.class;
                        case PROJECTILE -> CraftProjectile.class;
                        default -> CraftEntity.class;
                    };
        };
    }

    @Override
    public Entity newItemFrame(ErisServer server, EntityBridge entity) {
        return new org.bukkit.craftbukkit.entity.CraftItemFrame((CraftServer) server, entity);
    }

    @Override
    public Entity newHanging(ErisServer server, EntityBridge entity) {
        return new org.bukkit.craftbukkit.entity.CraftHanging((CraftServer) server, entity);
    }

    @Override
    public org.bukkit.entity.ThrownPotion newThrownPotion(ErisServer server, EntityBridge entity) {
        return new org.bukkit.craftbukkit.entity.CraftThrownPotion((CraftServer) server, entity);
    }

    @Override
    public org.bukkit.entity.AreaEffectCloud newAreaEffectCloud(
            ErisServer server, EntityBridge entity) {
        return new org.bukkit.craftbukkit.entity.CraftAreaEffectCloud((CraftServer) server, entity);
    }

    @Override
    public Entity newItemEntity(ErisServer server, EntityBridge entity) {
        CraftServer craft = (CraftServer) server;
        Object game = entity.nativeHandle();
        return game == null || game instanceof net.minecraft.world.entity.item.ItemEntity
                ? new org.bukkit.craftbukkit.entity.CraftItem(craft, entity)
                : new CraftEntity(craft, entity);
    }

    @Override
    public ErisItemStack newItemStack(
            ErisServer server, dev.brms.eris.bridge.ItemSnapshot snapshot) {
        return new org.bukkit.craftbukkit.inventory.CraftItemStack((CraftServer) server, snapshot);
    }

    @Override
    public ErisItemStack newItemStackMirror(
            ErisServer server, dev.brms.eris.bridge.LiveStack stack) {
        return new org.bukkit.craftbukkit.inventory.CraftItemStack((CraftServer) server, stack);
    }

    @Override
    public dev.brms.eris.mc1211.paper.BlockDataClasses blockDataClasses() {
        return new dev.brms.eris.mc1211.paper.BlockDataClasses(
                java.lang.invoke.MethodHandles.lookup(),
                org.bukkit.craftbukkit.block.data.CraftBlockData.class);
    }

    @Override
    public dev.brms.eris.mc1211.paper.ErisBlockState newBlockState(
            dev.brms.eris.mc1211.paper.ErisBlock block,
            dev.brms.eris.mc1211.paper.ErisBlockData data,
            boolean placed) {
        return new org.bukkit.craftbukkit.block.CraftBlockState(
                (org.bukkit.craftbukkit.block.CraftBlock) block, data, placed);
    }

    @Override
    public dev.brms.eris.mc1211.paper.ErisBlockState newSignState(
            dev.brms.eris.mc1211.paper.ErisBlock block,
            dev.brms.eris.mc1211.paper.ErisBlockData data,
            boolean placed,
            dev.brms.eris.mc1211.paper.ErisSign sign) {
        return new org.bukkit.craftbukkit.block.CraftSign(
                (org.bukkit.craftbukkit.block.CraftBlock) block, data, placed, sign);
    }

    @Override
    public dev.brms.eris.mc1211.paper.ErisBlockState newChestState(
            dev.brms.eris.mc1211.paper.ErisBlock block,
            dev.brms.eris.mc1211.paper.ErisBlockData data,
            boolean placed,
            dev.brms.eris.mc1211.paper.ErisChest chest) {
        return new org.bukkit.craftbukkit.block.CraftChest(
                (org.bukkit.craftbukkit.block.CraftBlock) block, data, placed, chest);
    }

    @Override
    public dev.brms.eris.mc1211.paper.ErisBlockState newLootableState(
            dev.brms.eris.mc1211.paper.ErisBlock block,
            dev.brms.eris.mc1211.paper.ErisBlockData data,
            boolean placed,
            dev.brms.eris.mc1211.paper.ErisLootableState lootable) {
        return new org.bukkit.craftbukkit.block.CraftLootableState(
                (org.bukkit.craftbukkit.block.CraftBlock) block, data, placed, lootable);
    }

    @Override
    public dev.brms.eris.mc1211.paper.ErisBlockState newHopperState(
            dev.brms.eris.mc1211.paper.ErisBlock block,
            dev.brms.eris.mc1211.paper.ErisBlockData data,
            boolean placed,
            dev.brms.eris.mc1211.paper.ErisHopper hopper) {
        return new org.bukkit.craftbukkit.block.CraftHopper(
                (org.bukkit.craftbukkit.block.CraftBlock) block, data, placed, hopper);
    }

    @Override
    public dev.brms.eris.mc1211.paper.ErisBlockState newContainerState(
            dev.brms.eris.mc1211.paper.ErisBlock block,
            dev.brms.eris.mc1211.paper.ErisBlockData data,
            boolean placed,
            dev.brms.eris.mc1211.paper.ErisContainerState state) {
        return new org.bukkit.craftbukkit.block.CraftContainerState(
                (org.bukkit.craftbukkit.block.CraftBlock) block, data, placed, state);
    }

    @Override
    public dev.brms.eris.mc1211.paper.ErisBlockState newTileState(
            dev.brms.eris.mc1211.paper.ErisBlock block,
            dev.brms.eris.mc1211.paper.ErisBlockData data,
            boolean placed,
            dev.brms.eris.mc1211.paper.ErisTileState state) {
        return org.bukkit.craftbukkit.block.CraftTileState.of(
                (org.bukkit.craftbukkit.block.CraftBlock) block, data, placed, state);
    }

    @Override
    public org.bukkit.inventory.DoubleChestInventory newDoubleChestInventory(
            ErisServer server,
            dev.brms.eris.bridge.InventoryBridge both,
            org.bukkit.inventory.Inventory left,
            org.bukkit.inventory.Inventory right) {
        return new org.bukkit.craftbukkit.inventory.CraftInventoryDoubleChest(
                server, both, left, right);
    }

    @Override
    @SuppressWarnings("deprecation") // the variant tells the breed, a mod's horse included
    public ErisInventory newInventory(
            ErisServer server,
            dev.brms.eris.bridge.InventoryBridge inventory,
            org.bukkit.inventory.InventoryHolder holder) {
        if (holder instanceof org.bukkit.entity.AbstractHorse horse) {
            return switch (horse.getVariant().name()) {
                case "HORSE" ->
                        new org.bukkit.craftbukkit.inventory.CraftHorseInventory(
                                server, inventory, holder);
                case "LLAMA" ->
                        new org.bukkit.craftbukkit.inventory.CraftLlamaInventory(
                                server, inventory, holder);
                default ->
                        new org.bukkit.craftbukkit.inventory.CraftSaddledInventory(
                                server, inventory, holder);
            };
        }
        var declared = ErisInventory.declaredType(inventory, holder);
        if (declared == org.bukkit.event.inventory.InventoryType.BREWING) {
            return new org.bukkit.craftbukkit.inventory.CraftInventoryBrewer(
                    server, inventory, holder);
        }
        if (ErisInventory.isFurnace(declared)) {
            return new org.bukkit.craftbukkit.inventory.CraftInventoryFurnace(
                    server, inventory, holder);
        }
        if (declared == null) {
            return new org.bukkit.craftbukkit.inventory.CraftInventory(server, inventory, holder);
        }
        // By name: an enum switch would initialise InventoryType, which needs the server.
        return switch (declared.name()) {
            case "WORKBENCH", "CRAFTING" ->
                    new org.bukkit.craftbukkit.inventory.CraftInventoryCrafting(
                            server, inventory, holder);
            case "ANVIL" ->
                    new org.bukkit.craftbukkit.inventory.CraftInventoryAnvil(
                            server, inventory, holder);
            case "SMITHING" ->
                    new org.bukkit.craftbukkit.inventory.CraftInventorySmithing(
                            server, inventory, holder);
            case "GRINDSTONE" ->
                    new org.bukkit.craftbukkit.inventory.CraftInventoryGrindstone(
                            server, inventory, holder);
            case "STONECUTTER" ->
                    new org.bukkit.craftbukkit.inventory.CraftInventoryStonecutter(
                            server, inventory, holder);
            case "LOOM" ->
                    new org.bukkit.craftbukkit.inventory.CraftInventoryLoom(
                            server, inventory, holder);
            case "CARTOGRAPHY" ->
                    new org.bukkit.craftbukkit.inventory.CraftInventoryCartography(
                            server, inventory, holder);
            case "ENCHANTING" ->
                    new org.bukkit.craftbukkit.inventory.CraftInventoryEnchanting(
                            server, inventory, holder);
            case "MERCHANT" ->
                    new org.bukkit.craftbukkit.inventory.CraftInventoryMerchant(
                            server, inventory, holder);
            default ->
                    new org.bukkit.craftbukkit.inventory.CraftInventory(server, inventory, holder);
        };
    }

    @Override
    public ErisPlayerInventory newPlayerInventory(
            ErisServer server,
            dev.brms.eris.bridge.InventoryBridge inventory,
            org.bukkit.inventory.InventoryHolder holder) {
        return new org.bukkit.craftbukkit.inventory.CraftInventoryPlayer(server, inventory, holder);
    }
}
