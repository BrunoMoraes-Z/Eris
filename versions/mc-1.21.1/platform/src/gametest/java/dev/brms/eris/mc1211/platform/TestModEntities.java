// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.monster.Zombie;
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

    /** A tameable animal. */
    public static final ResourceLocation HOUND_ID =
            ResourceLocation.fromNamespaceAndPath("erismod", "hound");

    /** Created when the registry event runs, as a mod's deferred register does. */
    public static volatile EntityType<Grumbler> GRUMBLER;

    public static volatile EntityType<Hound> HOUND;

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
                    helper.register(HOUND_ID, HOUND);
                });
    }

    @SubscribeEvent
    public static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(GRUMBLER, Zombie.createAttributes().build());
        event.put(HOUND, Wolf.createAttributes().build());
    }

    /** A zombie by another name. */
    public static final class Grumbler extends Zombie {
        public Grumbler(EntityType<? extends Zombie> type, Level level) {
            super(type, level);
        }
    }

    /** A wolf by another name. */
    public static final class Hound extends Wolf {
        public Hound(EntityType<? extends Wolf> type, Level level) {
            super(type, level);
        }
    }
}
