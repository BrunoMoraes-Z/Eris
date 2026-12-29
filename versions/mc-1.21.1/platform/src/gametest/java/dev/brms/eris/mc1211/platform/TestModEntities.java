// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.entity.animal.horse.Llama;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.entity.vehicle.ChestBoat;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

/**
 * Stand-ins for a mod's creatures (ADR-025): a monster and a tameable animal under a key the Paper
 * API does not know, so the binding must choose their interfaces from the bridge's category. Part
 * of the GameTest source set only; it never ships.
 */
@EventBusSubscriber(modid = ErisPlatform.MOD_ID)
public final class TestModEntities {

    /** A hostile mob (a {@code Monster} in Bukkit). */
    public static final ResourceLocation GRUMBLER_ID =
            ResourceLocation.fromNamespaceAndPath("erismod", "grumbler");

    /** A raider of its own. */
    public static final ResourceLocation MARAUDER_ID =
            ResourceLocation.fromNamespaceAndPath("erismod", "marauder");

    public static volatile EntityType<Marauder> MARAUDER;

    /** A tameable animal. */
    public static final ResourceLocation HOUND_ID =
            ResourceLocation.fromNamespaceAndPath("erismod", "hound");

    /** Created when the registry event runs, as a mod's deferred register does. */
    public static volatile EntityType<Grumbler> GRUMBLER;

    public static volatile EntityType<Hound> HOUND;

    /** A horse under a mod's key. */
    public static final ResourceLocation STEED_ID =
            ResourceLocation.fromNamespaceAndPath("erismod", "steed");

    /** An {@code AbstractHorse} of its own. */
    public static final ResourceLocation COURSER_ID =
            ResourceLocation.fromNamespaceAndPath("erismod", "courser");

    /** A llama under a mod's key. */
    public static final ResourceLocation PACK_LLAMA_ID =
            ResourceLocation.fromNamespaceAndPath("erismod", "pack_llama");

    /** A minecart of its own. */
    public static final ResourceLocation WAGON_ID =
            ResourceLocation.fromNamespaceAndPath("erismod", "wagon");

    /** A chest minecart under a mod's key, which /summon refuses. */
    public static final ResourceLocation FREIGHT_WAGON_ID =
            ResourceLocation.fromNamespaceAndPath("erismod", "freight_wagon");

    /** A boat of its own, with its own item. */
    public static final ResourceLocation SKIFF_ID =
            ResourceLocation.fromNamespaceAndPath("erismod", "skiff");

    /** A chest boat of its own. */
    public static final ResourceLocation BARGE_ID =
            ResourceLocation.fromNamespaceAndPath("erismod", "barge");

    /** A vehicle that is neither a boat nor a cart, as a flying carpet. */
    public static final ResourceLocation CARPET_ID =
            ResourceLocation.fromNamespaceAndPath("erismod", "carpet");

    public static volatile EntityType<Skiff> SKIFF;
    public static volatile EntityType<Barge> BARGE;
    public static volatile EntityType<Carpet> CARPET;

    public static volatile EntityType<Steed> STEED;
    public static volatile EntityType<Courser> COURSER;
    public static volatile EntityType<PackLlama> PACK_LLAMA;
    public static volatile EntityType<Wagon> WAGON;
    public static volatile EntityType<FreightWagon> FREIGHT_WAGON;

    /** An item that NeoForge turns into its own entity when it is dropped. */
    public static final ResourceLocation OWN_ENTITY_ITEM_ID =
            ResourceLocation.fromNamespaceAndPath("erismod", "own_entity_item");

    public static volatile Item OWN_ENTITY_ITEM;

    private TestModEntities() {}

    @SubscribeEvent
    public static void onRegister(RegisterEvent event) {
        event.register(
                Registries.ENTITY_TYPE,
                helper -> {
                    GRUMBLER =
                            EntityType.Builder.of(Grumbler::new, MobCategory.MONSTER)
                                    .sized(0.6F, 1.95F)
                                    .build("grumbler");
                    HOUND =
                            EntityType.Builder.of(Hound::new, MobCategory.CREATURE)
                                    .sized(0.6F, 0.85F)
                                    .build("hound");
                    helper.register(GRUMBLER_ID, GRUMBLER);
                    MARAUDER =
                            EntityType.Builder.of(Marauder::new, MobCategory.MONSTER)
                                    .sized(0.6F, 1.95F)
                                    .build("marauder");
                    helper.register(MARAUDER_ID, MARAUDER);
                    helper.register(HOUND_ID, HOUND);
                    STEED =
                            EntityType.Builder.of(Steed::new, MobCategory.CREATURE)
                                    .sized(1.4F, 1.6F)
                                    .build("steed");
                    COURSER =
                            EntityType.Builder.of(Courser::new, MobCategory.CREATURE)
                                    .sized(1.4F, 1.6F)
                                    .build("courser");
                    PACK_LLAMA =
                            EntityType.Builder.of(PackLlama::new, MobCategory.CREATURE)
                                    .sized(0.9F, 1.87F)
                                    .build("pack_llama");
                    WAGON =
                            EntityType.Builder.<Wagon>of(Wagon::new, MobCategory.MISC)
                                    .sized(0.98F, 0.7F)
                                    .build("wagon");
                    FREIGHT_WAGON =
                            EntityType.Builder.<FreightWagon>of(FreightWagon::new, MobCategory.MISC)
                                    .sized(0.98F, 0.7F)
                                    .noSummon()
                                    .build("freight_wagon");
                    SKIFF =
                            EntityType.Builder.<Skiff>of(Skiff::new, MobCategory.MISC)
                                    .sized(1.375F, 0.5625F)
                                    .build("skiff");
                    BARGE =
                            EntityType.Builder.<Barge>of(Barge::new, MobCategory.MISC)
                                    .sized(1.375F, 0.5625F)
                                    .build("barge");
                    CARPET =
                            EntityType.Builder.<Carpet>of(Carpet::new, MobCategory.MISC)
                                    .sized(1.0F, 0.1F)
                                    .build("carpet");
                    helper.register(SKIFF_ID, SKIFF);
                    helper.register(BARGE_ID, BARGE);
                    helper.register(CARPET_ID, CARPET);
                    helper.register(STEED_ID, STEED);
                    helper.register(COURSER_ID, COURSER);
                    helper.register(PACK_LLAMA_ID, PACK_LLAMA);
                    helper.register(WAGON_ID, WAGON);
                    helper.register(FREIGHT_WAGON_ID, FREIGHT_WAGON);
                });
    }

    @SubscribeEvent
    public static void onRegisterItems(RegisterEvent event) {
        event.register(
                Registries.ITEM,
                helper -> {
                    OWN_ENTITY_ITEM = new OwnEntityItem();
                    helper.register(OWN_ENTITY_ITEM_ID, OWN_ENTITY_ITEM);
                });
    }

    @SubscribeEvent
    public static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(GRUMBLER, Zombie.createAttributes().build());
        event.put(HOUND, Wolf.createAttributes().build());
        event.put(MARAUDER, Pillager.createAttributes().build());
        event.put(STEED, AbstractHorse.createBaseHorseAttributes().build());
        event.put(COURSER, AbstractHorse.createBaseHorseAttributes().build());
        event.put(PACK_LLAMA, Llama.createAttributes().build());
    }

    private static final class OwnEntityItem extends Item {
        OwnEntityItem() {
            super(new Item.Properties());
        }

        @Override
        public boolean hasCustomEntity(ItemStack stack) {
            return true;
        }

        @Override
        public Entity createEntity(Level level, Entity location, ItemStack stack) {
            return new OwnItemEntity(level, location, stack);
        }
    }

    /** The entity of {@link #OWN_ENTITY_ITEM}. */
    public static final class OwnItemEntity extends ItemEntity {
        public OwnItemEntity(Level level, Entity at, ItemStack stack) {
            super(level, at.getX(), at.getY(), at.getZ(), stack, 0, 0, 0);
            setNoGravity(true);
        }
    }

    /** A zombie by another name. */
    public static final class Grumbler extends Zombie {
        public Grumbler(EntityType<? extends Zombie> type, Level level) {
            super(type, level);
        }
    }

    /** A pillager by another name, as a mod's raider. */
    public static final class Marauder extends Pillager {
        public Marauder(EntityType<? extends Pillager> type, Level level) {
            super(type, level);
        }
    }

    /** A horse by another name. */
    public static final class Steed extends Horse {
        public Steed(EntityType<? extends Horse> type, Level level) {
            super(type, level);
        }
    }

    /** A horse that is none of the game's. */
    public static final class Courser extends AbstractHorse {
        public Courser(EntityType<? extends AbstractHorse> type, Level level) {
            super(type, level);
        }
    }

    /** A llama by another name. */
    public static final class PackLlama extends Llama {
        public PackLlama(EntityType<? extends Llama> type, Level level) {
            super(type, level);
        }
    }

    /** A minecart that is none of the game's. */
    public static final class Wagon extends AbstractMinecart {
        public Wagon(EntityType<?> type, Level level) {
            super(type, level);
        }

        @Override
        public AbstractMinecart.Type getMinecartType() {
            return AbstractMinecart.Type.RIDEABLE;
        }

        @Override
        protected Item getDropItem() {
            return Items.MINECART;
        }
    }

    /** A chest minecart by another name. */
    public static final class FreightWagon extends MinecartChest {
        public FreightWagon(EntityType<? extends MinecartChest> type, Level level) {
            super(type, level);
        }
    }

    /** A boat that is none of the game's. */
    public static final class Skiff extends Boat {
        public Skiff(EntityType<? extends Boat> type, Level level) {
            super(type, level);
        }

        @Override
        public Item getDropItem() {
            return OWN_ENTITY_ITEM;
        }
    }

    /** A chest boat by another name. */
    public static final class Barge extends ChestBoat {
        public Barge(EntityType<? extends Boat> type, Level level) {
            super(type, level);
        }
    }

    /** A vehicle of the game's base class only. */
    public static final class Carpet extends VehicleEntity {
        public Carpet(EntityType<?> type, Level level) {
            super(type, level);
        }

        @Override
        protected Item getDropItem() {
            return Items.RED_CARPET;
        }

        @Override
        protected void defineSynchedData(SynchedEntityData.Builder builder) {
            super.defineSynchedData(builder);
        }

        @Override
        protected void readAdditionalSaveData(CompoundTag tag) {}

        @Override
        protected void addAdditionalSaveData(CompoundTag tag) {}
    }

    /** A wolf by another name. */
    public static final class Hound extends Wolf {
        public Hound(EntityType<? extends Wolf> type, Level level) {
            super(type, level);
        }
    }
}
