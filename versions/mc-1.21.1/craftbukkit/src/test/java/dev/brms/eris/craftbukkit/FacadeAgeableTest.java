// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.craftbukkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.MerchantBridge;
import dev.brms.eris.bridge.MerchantTrade;
import dev.brms.eris.bridge.OpenView;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.TickSource;
import dev.brms.eris.mc1211.paper.EntityShape;
import dev.brms.eris.mc1211.paper.ErisServer;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.entity.Ageable;
import org.junit.jupiter.api.Test;
import sun.reflect.ReflectionFactory;

/**
 * Under the facade the Ageable shapes get Ageable wrappers; without it they do not (the binding's
 * {@code WorldEntityTest}).
 */
class FacadeAgeableTest {

    private static <T> T answering(Class<T> type, String method, Object answer) {
        return type.cast(
                Proxy.newProxyInstance(
                        FacadeAgeableTest.class.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, called, args) -> called.getName().equals(method) ? answer : null));
    }

    private static <T> T answering(Class<T> type, Map<String, Object> answers) {
        return type.cast(
                Proxy.newProxyInstance(
                        FacadeAgeableTest.class.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, called, args) -> answers.get(called.getName())));
    }

    /**
     * A server that only knows it is off the main thread, which is all building a wrapper asks. A
     * real one needs a running Minecraft server, so no constructor runs.
     */
    private static CraftServer offThreadServer() throws Exception {
        TickSource ticks = answering(TickSource.class, "isMainThread", false);
        Constructor<?> allocate =
                ReflectionFactory.getReflectionFactory()
                        .newConstructorForSerialization(
                                CraftServer.class, Object.class.getDeclaredConstructor());
        CraftServer server = (CraftServer) allocate.newInstance();
        Field bridge = ErisServer.class.getDeclaredField("bridge");
        bridge.setAccessible(true);
        bridge.set(server, answering(GameBridge.class, "ticks", ticks));
        return server;
    }

    private static Object wrap(String typeKey, EntityShape shape) throws Exception {
        LivingEntityBridge entity = answering(LivingEntityBridge.class, "typeKey", typeKey);
        return new CraftFacadeImpl().newLivingEntity(offThreadServer(), entity, shape);
    }

    @Test
    void theFacadeWrappersOfTheAgeableShapesAreAgeable() throws Exception {
        assertThat(wrap("minecraft:villager", EntityShape.AGEABLE_CREATURE))
                .isInstanceOf(Ageable.class);
        assertThat(wrap("minecraft:zombie", EntityShape.AGEABLE_MONSTER))
                .isInstanceOf(Ageable.class);
        assertThat(wrap("minecraft:cow", EntityShape.ANIMALS)).isInstanceOf(Ageable.class);
        assertThat(wrap("minecraft:creeper", EntityShape.MONSTER)).isNotInstanceOf(Ageable.class);
        assertThat(wrap("somemod:golem", EntityShape.CREATURE)).isNotInstanceOf(Ageable.class);
    }

    /** ADR-071 W1: the facade's typed wrappers, and the class announced for a spawn. */
    @Test
    void theFacadeWrappersOfTheTypesOfAdr071HaveTheirInterfaces() throws Exception {
        var facade = new CraftFacadeImpl();
        Object[][] rows = {
            {"cod", EntityShape.CREATURE, org.bukkit.entity.Cod.class},
            {"salmon", EntityShape.CREATURE, org.bukkit.entity.Salmon.class},
            {"tropical_fish", EntityShape.CREATURE, org.bukkit.entity.TropicalFish.class},
            {"pufferfish", EntityShape.CREATURE, org.bukkit.entity.PufferFish.class},
            {"tadpole", EntityShape.CREATURE, org.bukkit.entity.Tadpole.class},
            {"villager", EntityShape.AGEABLE_CREATURE, org.bukkit.entity.Villager.class},
            {
                "wandering_trader",
                EntityShape.AGEABLE_CREATURE,
                org.bukkit.entity.WanderingTrader.class
            }
        };
        for (Object[] row : rows) {
            String key = "minecraft:" + row[0];
            EntityShape shape = (EntityShape) row[1];
            Object wrapper = wrap(key, shape);
            assertThat(wrapper)
                    .as(key)
                    .isInstanceOf((Class<?>) row[2])
                    .isInstanceOf(org.bukkit.craftbukkit.entity.CraftCreature.class);
            assertThat(wrapper.getClass()).isEqualTo(facade.wrapperClass(key, shape, true));
        }
        EntityBridge orb = answering(EntityBridge.class, "typeKey", "minecraft:experience_orb");
        var wrapped = facade.newEntity(offThreadServer(), orb, EntityShape.PLAIN);
        assertThat(wrapped).isInstanceOf(org.bukkit.entity.ExperienceOrb.class);
        assertThat(wrapped.getClass())
                .isEqualTo(
                        facade.wrapperClass("minecraft:experience_orb", EntityShape.PLAIN, false));
    }

    /** ADR-071 W2: the mob types, and the class announced for a spawn. */
    @Test
    void theFacadeWrappersOfTheMobTypesHaveTheirInterfaces() throws Exception {
        var facade = new CraftFacadeImpl();
        Object[][] rows = {
            {"slime", EntityShape.MOB, org.bukkit.entity.Slime.class},
            {"magma_cube", EntityShape.MOB, org.bukkit.entity.MagmaCube.class},
            {"turtle", EntityShape.ANIMALS, org.bukkit.entity.Turtle.class},
            {"witch", EntityShape.RAIDER, org.bukkit.entity.Witch.class},
            {"warden", EntityShape.MONSTER, org.bukkit.entity.Warden.class},
            {"piglin", EntityShape.AGEABLE_MONSTER, org.bukkit.entity.Piglin.class},
            {"ender_dragon", EntityShape.MOB, org.bukkit.entity.EnderDragon.class},
            {"sheep", EntityShape.ANIMALS, org.bukkit.entity.Sheep.class},
            {"strider", EntityShape.ANIMALS, org.bukkit.entity.Strider.class},
            {"shulker", EntityShape.CREATURE, org.bukkit.entity.Shulker.class},
            {"elder_guardian", EntityShape.MONSTER, org.bukkit.entity.ElderGuardian.class},
            {"bat", EntityShape.MOB, org.bukkit.entity.Bat.class},
            {"evoker", EntityShape.RAIDER, org.bukkit.entity.Evoker.class},
            {"illusioner", EntityShape.RAIDER, org.bukkit.entity.Illusioner.class},
            {"skeleton_horse", EntityShape.ABSTRACT_HORSE, org.bukkit.entity.SkeletonHorse.class},
            {"horse", EntityShape.ABSTRACT_HORSE, org.bukkit.entity.AbstractHorse.class},
            {"donkey", EntityShape.ABSTRACT_HORSE, org.bukkit.entity.AbstractHorse.class},
            {"llama", EntityShape.ABSTRACT_HORSE, org.bukkit.entity.AbstractHorse.class},
            {"camel", EntityShape.ABSTRACT_HORSE, org.bukkit.entity.AbstractHorse.class},
        };
        for (Object[] row : rows) {
            String key = "minecraft:" + row[0];
            EntityShape shape = (EntityShape) row[1];
            Object wrapper = wrap(key, shape);
            assertThat(wrapper)
                    .as(key)
                    .isInstanceOf((Class<?>) row[2])
                    .isInstanceOf(org.bukkit.craftbukkit.entity.CraftLivingEntity.class);
            assertThat(wrapper.getClass()).isEqualTo(facade.wrapperClass(key, shape, true));
        }
        String ball = "minecraft:dragon_fireball";
        var wrapped =
                facade.newEntity(
                        offThreadServer(),
                        answering(EntityBridge.class, "typeKey", ball),
                        EntityShape.PROJECTILE);
        assertThat(wrapped).isInstanceOf(org.bukkit.entity.DragonFireball.class);
        assertThat(wrapped.getClass())
                .isEqualTo(facade.wrapperClass(ball, EntityShape.PROJECTILE, false));
    }

    /** The facade's villager forwards {@code Merchant} to the window somebody trades in. */
    @Test
    void theFacadeVillagerAnswersFromTheWindowItIsTradedIn() throws Exception {
        UUID uuid = UUID.randomUUID();
        LivingEntityBridge trader =
                answering(
                        LivingEntityBridge.class,
                        Map.of("uuid", uuid, "typeKey", "minecraft:villager"));
        MerchantTrade trade =
                new MerchantTrade(
                        ItemSnapshot.of("minecraft:bread", 6),
                        List.of(ItemSnapshot.of("minecraft:emerald", 3)),
                        0,
                        16,
                        true,
                        1,
                        0.05f,
                        0,
                        0);
        MerchantBridge merchant =
                answering(
                        MerchantBridge.class,
                        Map.of("entity", Optional.of(trader), "trades", List.of(trade)));
        InventoryBridge top = answering(InventoryBridge.class, "merchant", Optional.of(merchant));
        PlayerBridge player =
                answering(
                        PlayerBridge.class,
                        "openView",
                        new OpenView(Optional.of(top), "Trade", "minecraft:merchant"));
        CraftServer server = offThreadServer();
        Field bridge = ErisServer.class.getDeclaredField("bridge");
        bridge.setAccessible(true);
        bridge.set(
                server,
                answering(
                        GameBridge.class,
                        Map.of(
                                "ticks",
                                answering(TickSource.class, "isMainThread", false),
                                "onlinePlayers",
                                List.of(player))));

        var villager =
                (org.bukkit.entity.Villager)
                        new CraftFacadeImpl()
                                .newLivingEntity(server, trader, EntityShape.AGEABLE_CREATURE);
        assertThat(villager.isTrading()).isTrue();
        assertThat(villager.getRecipeCount()).isEqualTo(1);
    }

    @Test
    void theFacadeContainerCartsNameTheirMinecartMaterial() throws Exception {
        for (String cart : new String[] {"chest_minecart", "hopper_minecart"}) {
            EntityBridge entity = answering(EntityBridge.class, "typeKey", "minecraft:" + cart);
            var wrapper =
                    new CraftFacadeImpl().newEntity(offThreadServer(), entity, EntityShape.PLAIN);
            assertThat(((org.bukkit.entity.Minecart) wrapper).getMinecartMaterial().name())
                    .isEqualTo(cart.toUpperCase(java.util.Locale.ROOT));
        }
    }

    @Test
    void theFacadeWrapperOfATntCartIsAnExplosiveMinecart() throws Exception {
        EntityBridge entity = answering(EntityBridge.class, "typeKey", "minecraft:tnt_minecart");
        var wrapper =
                new CraftFacadeImpl().newEntity(offThreadServer(), entity, EntityShape.MINECART);

        assertThat(wrapper).isInstanceOf(org.bukkit.entity.minecart.ExplosiveMinecart.class);
        assertThat(((org.bukkit.entity.Minecart) wrapper).getMinecartMaterial())
                .isEqualTo(org.bukkit.Material.TNT_MINECART);
    }

    @Test
    void theFacadeWrapperOfEveryCartIsAMinecart() throws Exception {
        var facade = new CraftFacadeImpl();
        for (String key :
                new String[] {
                    "minecraft:minecart",
                    "minecraft:chest_minecart",
                    "minecraft:furnace_minecart",
                    "minecraft:tnt_minecart",
                    "minecraft:hopper_minecart",
                    "minecraft:spawner_minecart",
                    "minecraft:command_block_minecart",
                    "somemod:wagon"
                }) {
            EntityBridge entity = answering(EntityBridge.class, "typeKey", key);
            var wrapper = facade.newEntity(offThreadServer(), entity, EntityShape.MINECART);
            assertThat(wrapper).as(key).isInstanceOf(org.bukkit.entity.Minecart.class);
            assertThat(wrapper.getClass())
                    .as(key)
                    .isEqualTo(facade.wrapperClass(key, EntityShape.MINECART, false));
        }
    }

    @Test
    void theFacadeWrappersOfVehiclesHaveTheirTypes() throws Exception {
        var facade = new CraftFacadeImpl();
        Object[][] rows = {
            {"minecraft:boat", EntityShape.BOAT, org.bukkit.entity.Boat.class},
            {"minecraft:chest_boat", EntityShape.CHEST_BOAT, org.bukkit.entity.ChestBoat.class},
            {"somemod:carpet", EntityShape.VEHICLE, org.bukkit.entity.Vehicle.class},
            {"minecraft:egg", EntityShape.PROJECTILE, org.bukkit.entity.Egg.class},
            {"minecraft:arrow", EntityShape.PROJECTILE, org.bukkit.entity.Arrow.class},
            {
                "minecraft:spectral_arrow",
                EntityShape.PROJECTILE,
                org.bukkit.entity.SpectralArrow.class
            },
            {"minecraft:trident", EntityShape.PROJECTILE, org.bukkit.entity.Trident.class},
            {"minecraft:snowball", EntityShape.PROJECTILE, org.bukkit.entity.Snowball.class},
            {"minecraft:ender_pearl", EntityShape.PROJECTILE, org.bukkit.entity.EnderPearl.class},
            {"minecraft:potion", EntityShape.PROJECTILE, org.bukkit.entity.ThrownPotion.class},
            {
                "minecraft:area_effect_cloud",
                EntityShape.PLAIN,
                org.bukkit.entity.AreaEffectCloud.class
            },
            {
                "minecraft:experience_bottle",
                EntityShape.PROJECTILE,
                org.bukkit.entity.ThrownExpBottle.class
            },
            {"minecraft:firework_rocket", EntityShape.PROJECTILE, org.bukkit.entity.Firework.class}
        };
        for (Object[] row : rows) {
            String key = (String) row[0];
            EntityShape shape = (EntityShape) row[1];
            EntityBridge entity = answering(EntityBridge.class, "typeKey", key);
            var wrapper = facade.newEntity(offThreadServer(), entity, shape);
            assertThat(wrapper)
                    .as(key)
                    .isInstanceOf((Class<?>) row[2])
                    .isInstanceOf(org.bukkit.craftbukkit.entity.CraftEntity.class);
            assertThat(wrapper.getClass())
                    .as(key)
                    .isEqualTo(facade.wrapperClass(key, shape, false));
        }
    }

    /** A spawn by class is judged by these: they must be the classes the facade creates. */
    @Test
    void theAnnouncedWrapperClassesAreTheOnesCreated() throws Exception {
        var facade = new CraftFacadeImpl();
        for (EntityShape shape : EntityShape.values()) {
            // The shapes of a living entity: a minecart is never one.
            if (shape != EntityShape.PLAIN
                    && shape != EntityShape.PROJECTILE
                    && shape != EntityShape.MINECART
                    && shape != EntityShape.BOAT
                    && shape != EntityShape.CHEST_BOAT
                    && shape != EntityShape.VEHICLE) {
                for (String key : new String[] {"minecraft:cow", "minecraft:armor_stand"}) {
                    assertThat(wrap(key, shape).getClass())
                            .as(key + " " + shape)
                            .isEqualTo(facade.wrapperClass(key, shape, true));
                }
            }
        }
        for (String key :
                new String[] {
                    "minecraft:small_fireball",
                    "minecraft:fireball",
                    "minecraft:hopper_minecart",
                    "minecraft:chest_minecart",
                    "minecraft:tnt_minecart",
                    "minecraft:end_crystal",
                    "minecraft:tnt",
                    "minecraft:arrow",
                    "minecraft:boat"
                }) {
            EntityShape shape =
                    key.endsWith("fireball") || key.endsWith("arrow")
                            ? EntityShape.PROJECTILE
                            : EntityShape.PLAIN;
            EntityBridge entity = answering(EntityBridge.class, "typeKey", key);
            assertThat(facade.newEntity(offThreadServer(), entity, shape).getClass())
                    .as(key)
                    .isEqualTo(facade.wrapperClass(key, shape, false));
        }
    }
}
