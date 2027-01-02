// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.craftbukkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.ServiceLoader;
import org.bukkit.configuration.serialization.ConfigurationSerializable;
import org.bukkit.configuration.serialization.ConfigurationSerialization;
import org.bukkit.permissions.PermissibleBase;
import org.junit.jupiter.api.Test;

/**
 * The shape plugins depend on, checked without Minecraft on the class path: class names, the class
 * chain, visibility and the {@code perm} field LuckPerms reflects on (verified against the Paper
 * 1.21.1-133 server jar with {@code javap}: {@code protected final PermissibleBase perm} in {@code
 * CraftHumanEntity}). The members that return Minecraft types are exercised by the NMS GameTests.
 */
class FacadeShapeTest {

    private Class<?> load(String name) throws ClassNotFoundException {
        return Class.forName(name, false, getClass().getClassLoader());
    }

    private final ClassLoader loader = getClass().getClassLoader();

    @Test
    void theCraftClassesArePublicWithPaperNames() throws Exception {
        for (String name :
                new String[] {
                    "org.bukkit.craftbukkit.CraftServer",
                    "org.bukkit.craftbukkit.CraftWorld",
                    "org.bukkit.craftbukkit.CraftChunk",
                    "org.bukkit.craftbukkit.entity.CraftEntity",
                    "org.bukkit.craftbukkit.entity.CraftLivingEntity",
                    "org.bukkit.craftbukkit.entity.CraftHumanEntity",
                    "org.bukkit.craftbukkit.entity.CraftPlayer"
                }) {
            assertThat(Modifier.isPublic(load(name).getModifiers())).as(name).isTrue();
        }
        // Paper: CraftServer is final, CraftPlayer is not.
        assertThat(Modifier.isFinal(load("org.bukkit.craftbukkit.CraftServer").getModifiers()))
                .isTrue();
        assertThat(
                        Modifier.isFinal(
                                load("org.bukkit.craftbukkit.entity.CraftPlayer").getModifiers()))
                .isFalse();
    }

    /** As Paper's, or a saved stack names a class that nothing can load. */
    @Test
    void theCraftItemStackIsSavedAsAnItemStack() throws Exception {
        assertThat(
                        ConfigurationSerialization.getAlias(
                                load("org.bukkit.craftbukkit.inventory.CraftItemStack")
                                        .asSubclass(ConfigurationSerializable.class)))
                .isEqualTo("org.bukkit.inventory.ItemStack");
    }

    /** A view is made from the stack object, never from a slot (ADR-049). */
    @Test
    void theCraftItemStackViewsAStackObject() throws Exception {
        Class<?> stack = load("org.bukkit.craftbukkit.inventory.CraftItemStack");

        assertThat(stack.getConstructors())
                .extracting(constructor -> constructor.getParameterTypes()[1].getSimpleName())
                .containsExactlyInAnyOrder("ItemSnapshot", "LiveStack", "Cell");
    }

    /** Paper's names and chain for the stations (javap of the build 133 server jar). */
    @Test
    void theStationInventoriesHavePapersChain() throws Exception {
        Class<?> base = load("org.bukkit.craftbukkit.inventory.CraftInventory");
        Class<?> result = load("org.bukkit.craftbukkit.inventory.CraftResultInventory");
        for (String station :
                new String[] {
                    "Anvil", "Smithing", "Grindstone", "Stonecutter", "Loom", "Cartography"
                }) {
            Class<?> type = load("org.bukkit.craftbukkit.inventory.CraftInventory" + station);
            assertThat(type.getSuperclass()).isEqualTo(result);
            assertThat(load("org.bukkit.inventory." + station + "Inventory"))
                    .isAssignableFrom(type);
        }
        for (String other : new String[] {"Crafting", "Enchanting", "Merchant"}) {
            Class<?> type = load("org.bukkit.craftbukkit.inventory.CraftInventory" + other);
            assertThat(type.getSuperclass()).isEqualTo(base);
            assertThat(load("org.bukkit.inventory." + other + "Inventory")).isAssignableFrom(type);
        }
    }

    @Test
    void theChainReachesTheEverythingThePlayerIs() throws Exception {
        Class<?> craftPlayer = load("org.bukkit.craftbukkit.entity.CraftPlayer");

        assertThat(org.bukkit.entity.Player.class).isAssignableFrom(craftPlayer);
        assertThat(load("org.bukkit.craftbukkit.entity.CraftHumanEntity"))
                .isAssignableFrom(craftPlayer);
        assertThat(load("org.bukkit.craftbukkit.entity.CraftLivingEntity"))
                .isAssignableFrom(craftPlayer);
        assertThat(load("org.bukkit.craftbukkit.entity.CraftEntity")).isAssignableFrom(craftPlayer);
        // Single inheritance: the Craft chain is the chain; the Eris object is owned, not extended.
        assertThat(load("dev.brms.eris.mc1211.paper.ErisPlayer").isAssignableFrom(craftPlayer))
                .isFalse();
        assertThat(load("dev.brms.eris.mc1211.paper.ErisEntity")).isAssignableFrom(craftPlayer);
        assertThat(load("dev.brms.eris.mc1211.paper.ErisServer"))
                .isAssignableFrom(load("org.bukkit.craftbukkit.CraftServer"));
        assertThat(org.bukkit.Server.class)
                .isAssignableFrom(load("org.bukkit.craftbukkit.CraftServer"));
    }

    @Test
    void theBlockClassesArePublicWithPaperNamesAndChains() throws Exception {
        Class<?> block = load("org.bukkit.craftbukkit.block.CraftBlock");
        Class<?> state = load("org.bukkit.craftbukkit.block.CraftBlockState");
        Class<?> data = load("org.bukkit.craftbukkit.block.data.CraftBlockData");
        for (Class<?> type : new Class<?>[] {block, state, data}) {
            assertThat(Modifier.isPublic(type.getModifiers())).as(type.getName()).isTrue();
        }
        assertThat(org.bukkit.block.Block.class).isAssignableFrom(block);
        assertThat(org.bukkit.block.BlockState.class).isAssignableFrom(state);
        assertThat(org.bukkit.block.data.BlockData.class).isAssignableFrom(data);
        assertThat(load("dev.brms.eris.mc1211.paper.ErisBlock")).isAssignableFrom(block);
        assertThat(load("dev.brms.eris.mc1211.paper.ErisBlockState")).isAssignableFrom(state);
        assertThat(load("dev.brms.eris.mc1211.paper.ErisBlockData")).isAssignableFrom(data);
        for (String member : new String[] {"getNMS", "getPosition", "getHandle"}) {
            assertThat(
                            java.util.Arrays.stream(block.getMethods())
                                    .anyMatch(m -> m.getName().equals(member)))
                    .as(member)
                    .isTrue();
        }
        for (String member : new String[] {"getState", "fromData", "createData", "newData"}) {
            assertThat(
                            java.util.Arrays.stream(data.getMethods())
                                    .anyMatch(m -> m.getName().equals(member)))
                    .as(member)
                    .isTrue();
        }
    }

    @Test
    void nonPlayerEntitiesAndWorldsGetCraftClassesToo() throws Exception {
        // CraftEntity -> CraftLivingEntity: a zombie is a CraftLivingEntity, never a Player.
        assertThat(load("org.bukkit.craftbukkit.entity.CraftEntity"))
                .isAssignableFrom(load("org.bukkit.craftbukkit.entity.CraftLivingEntity"));
        assertThat(org.bukkit.entity.LivingEntity.class)
                .isAssignableFrom(load("org.bukkit.craftbukkit.entity.CraftLivingEntity"));
        assertThat(
                        org.bukkit.entity.Player.class.isAssignableFrom(
                                load("org.bukkit.craftbukkit.entity.CraftLivingEntity")))
                .isFalse();
        assertThat(org.bukkit.entity.Entity.class)
                .isAssignableFrom(load("org.bukkit.craftbukkit.entity.CraftEntity"));
        assertThat(dev.brms.eris.mc1211.paper.ErisWorld.class)
                .isAssignableFrom(load("org.bukkit.craftbukkit.CraftWorld"));
        assertThat(dev.brms.eris.mc1211.paper.ErisChunk.class)
                .isAssignableFrom(load("org.bukkit.craftbukkit.CraftChunk"));
    }

    /** ADR-025 decision 3 under the facade: the Craft classes keep the interfaces of the shapes. */
    @Test
    void theShapeClassesKeepTheBukkitInterfacesAndTheCraftEntityChain() throws Exception {
        String pkg = "org.bukkit.craftbukkit.entity.";
        Class<?> craftEntity = load(pkg + "CraftEntity");
        Class<?> living = load(pkg + "CraftLivingEntity");
        Class<?> mob = load(pkg + "CraftMob");
        Class<?> creature = load(pkg + "CraftCreature");
        Class<?> monster = load(pkg + "CraftMonster");
        Class<?> animals = load(pkg + "CraftAnimals");
        Class<?> tameable = load(pkg + "CraftTameable");
        Class<?> projectile = load(pkg + "CraftProjectile");

        assertThat(living).isAssignableFrom(mob);
        assertThat(mob).isAssignableFrom(creature);
        assertThat(creature).isAssignableFrom(monster);
        assertThat(creature).isAssignableFrom(animals);
        assertThat(animals).isAssignableFrom(tameable);
        assertThat(craftEntity).isAssignableFrom(projectile);
        assertThat(living.isAssignableFrom(projectile)).isFalse();
        assertThat(org.bukkit.entity.Mob.class).isAssignableFrom(mob);
        assertThat(org.bukkit.entity.Creature.class).isAssignableFrom(creature);
        assertThat(org.bukkit.entity.Monster.class).isAssignableFrom(monster);
        assertThat(org.bukkit.entity.Animals.class).isAssignableFrom(animals);
        assertThat(org.bukkit.entity.Tameable.class).isAssignableFrom(tameable);
        assertThat(org.bukkit.entity.Projectile.class).isAssignableFrom(projectile);
        Class<?> small = load(pkg + "CraftSmallFireball");
        Class<?> large = load(pkg + "CraftLargeFireball");
        assertThat(projectile).isAssignableFrom(small);
        assertThat(projectile).isAssignableFrom(large);
        assertThat(org.bukkit.entity.SmallFireball.class).isAssignableFrom(small);
        assertThat(org.bukkit.entity.LargeFireball.class).isAssignableFrom(large);
        // A monster is not an animal and a plain living entity is neither.
        assertThat(org.bukkit.entity.Animals.class.isAssignableFrom(monster)).isFalse();
        assertThat(org.bukkit.entity.Monster.class.isAssignableFrom(animals)).isFalse();
        assertThat(org.bukkit.entity.Mob.class.isAssignableFrom(living)).isFalse();
        for (Class<?> type :
                new Class<?>[] {mob, creature, monster, animals, tameable, projectile}) {
            assertThat(Modifier.isPublic(type.getModifiers())).as(type.getName()).isTrue();
        }
        // getHandle() stays on every class: the living chain returns the LivingEntity.
        assertThat(living.getMethod("getHandle").getReturnType())
                .isEqualTo(net.minecraft.world.entity.LivingEntity.class);
        assertThat(mob.getMethod("getHandle").getReturnType())
                .isEqualTo(net.minecraft.world.entity.LivingEntity.class);
        assertThat(projectile.getMethod("getHandle").getReturnType())
                .isEqualTo(net.minecraft.world.entity.Entity.class);
    }

    /** ADR-045: the mobs protection plugins test with instanceof. */
    @Test
    void theNamedMobsKeepTheirBukkitInterfacesAndTheCraftChain() throws Exception {
        String pkg = "org.bukkit.craftbukkit.entity.";
        assertThat(load(pkg + "CraftMonster"))
                .isAssignableFrom(load(pkg + "CraftEnderman"))
                .isAssignableFrom(load(pkg + "CraftWither"));
        assertThat(load(pkg + "CraftCreature")).isAssignableFrom(load(pkg + "CraftSnowman"));
        assertThat(org.bukkit.entity.Enderman.class).isAssignableFrom(load(pkg + "CraftEnderman"));
        assertThat(org.bukkit.entity.Snowman.class).isAssignableFrom(load(pkg + "CraftSnowman"));
        assertThat(org.bukkit.entity.Wither.class).isAssignableFrom(load(pkg + "CraftWither"));
    }

    /** ADR-045: the factory picks those classes by the type key, whatever the shape says. */
    @Test
    void theFactoryBuildsTheNamedMobsByTheirTypeKey() {
        assertThat(mob("minecraft:enderman")).isInstanceOf(org.bukkit.entity.Enderman.class);
        assertThat(mob("minecraft:snow_golem")).isInstanceOf(org.bukkit.entity.Snowman.class);
        assertThat(mob("minecraft:wither")).isInstanceOf(org.bukkit.entity.Wither.class);
        assertThat(mob("minecraft:zombie"))
                .isNotInstanceOfAny(
                        org.bukkit.entity.Enderman.class,
                        org.bukkit.entity.Snowman.class,
                        org.bukkit.entity.Wither.class);
    }

    private org.bukkit.entity.LivingEntity mob(String typeKey) {
        var bridge =
                (dev.brms.eris.bridge.LivingEntityBridge)
                        stub(dev.brms.eris.bridge.LivingEntityBridge.class, typeKey);
        try {
            return new CraftFacadeImpl()
                    .newLivingEntity(
                            server(), bridge, dev.brms.eris.mc1211.paper.EntityShape.MONSTER);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /**
     * A server that is never constructed: building a wrapper only asks it whether this is the main
     * thread, which its game bridge answers with no.
     */
    private dev.brms.eris.mc1211.paper.ErisServer server() throws ReflectiveOperationException {
        Object server =
                sun.reflect.ReflectionFactory.getReflectionFactory()
                        .newConstructorForSerialization(
                                load("org.bukkit.craftbukkit.CraftServer"),
                                Object.class.getDeclaredConstructor())
                        .newInstance();
        Field bridge = dev.brms.eris.mc1211.paper.ErisServer.class.getDeclaredField("bridge");
        bridge.setAccessible(true);
        bridge.set(server, stub(dev.brms.eris.bridge.GameBridge.class, ""));
        return (dev.brms.eris.mc1211.paper.ErisServer) server;
    }

    /** Answers the type key, false, and another stub for every interface. */
    private Object stub(Class<?> type, String typeKey) {
        return java.lang.reflect.Proxy.newProxyInstance(
                loader,
                new Class<?>[] {type},
                (proxy, method, args) -> {
                    if (method.getName().equals("typeKey")) {
                        return typeKey;
                    }
                    if (method.getReturnType() == boolean.class) {
                        return false;
                    }
                    return method.getReturnType().isInterface()
                            ? stub(method.getReturnType(), typeKey)
                            : null;
                });
    }

    /** ADR-039: the holders protection plugins branch on, under Paper's chains. */
    @Test
    void theHopperHoldersKeepTheirBukkitInterfacesAndTheCraftChain() throws Exception {
        Class<?> state = load("org.bukkit.craftbukkit.block.CraftBlockState");
        Class<?> entity = load("org.bukkit.craftbukkit.entity.CraftEntity");

        Class<?> hopper = load("org.bukkit.craftbukkit.block.CraftHopper");
        assertThat(state).isAssignableFrom(hopper);
        assertThat(org.bukkit.block.Hopper.class).isAssignableFrom(hopper);
        Class<?> other = load("org.bukkit.craftbukkit.block.CraftContainerState");
        assertThat(state).isAssignableFrom(other);
        assertThat(org.bukkit.inventory.InventoryHolder.class).isAssignableFrom(other);
        Class<?> cart = load("org.bukkit.craftbukkit.entity.CraftMinecartHopper");
        assertThat(entity).isAssignableFrom(cart);
        assertThat(org.bukkit.entity.minecart.HopperMinecart.class).isAssignableFrom(cart);
        Class<?> chestCart = load("org.bukkit.craftbukkit.entity.CraftMinecartChest");
        assertThat(entity).isAssignableFrom(chestCart);
        assertThat(org.bukkit.entity.minecart.StorageMinecart.class).isAssignableFrom(chestCart);
        Class<?> tntCart = load("org.bukkit.craftbukkit.entity.CraftMinecartTNT");
        assertThat(entity).isAssignableFrom(tntCart);
        assertThat(org.bukkit.entity.minecart.ExplosiveMinecart.class).isAssignableFrom(tntCart);
        assertThat(org.bukkit.inventory.DoubleChestInventory.class)
                .isAssignableFrom(
                        load("org.bukkit.craftbukkit.inventory.CraftInventoryDoubleChest"));
    }

    /** ADR-039: the types protection plugins test for in hanging and damage events. */
    @Test
    void theDecorationClassesKeepPaperNamesAndChains() throws Exception {
        String pkg = "org.bukkit.craftbukkit.entity.";
        Class<?> entity = load(pkg + "CraftEntity");
        Class<?> hanging = load(pkg + "CraftHanging");
        Class<?> frame = load(pkg + "CraftItemFrame");
        assertThat(entity).isAssignableFrom(hanging);
        assertThat(org.bukkit.entity.Hanging.class).isAssignableFrom(hanging);
        assertThat(hanging).isAssignableFrom(frame);
        assertThat(org.bukkit.entity.ItemFrame.class).isAssignableFrom(frame);
        assertThat(frame).isAssignableFrom(load(pkg + "CraftGlowItemFrame"));
        assertThat(org.bukkit.entity.GlowItemFrame.class)
                .isAssignableFrom(load(pkg + "CraftGlowItemFrame"));
        assertThat(hanging).isAssignableFrom(load(pkg + "CraftPainting"));
        assertThat(org.bukkit.entity.Painting.class).isAssignableFrom(load(pkg + "CraftPainting"));
        assertThat(org.bukkit.entity.LeashHitch.class).isAssignableFrom(load(pkg + "CraftLeash"));
        assertThat(entity).isAssignableFrom(load(pkg + "CraftTNTPrimed"));
        assertThat(org.bukkit.entity.TNTPrimed.class)
                .isAssignableFrom(load(pkg + "CraftTNTPrimed"));
        assertThat(entity).isAssignableFrom(load(pkg + "CraftEnderCrystal"));
        assertThat(org.bukkit.entity.EnderCrystal.class)
                .isAssignableFrom(load(pkg + "CraftEnderCrystal"));
        assertThat(load(pkg + "CraftLivingEntity")).isAssignableFrom(load(pkg + "CraftArmorStand"));
        assertThat(org.bukkit.entity.ArmorStand.class)
                .isAssignableFrom(load(pkg + "CraftArmorStand"));
    }

    /**
     * Paper's typed {@code getHandle()} of each class an exact type reaches ({@code javap} of the
     * build 133 server jar, signatures only): a compiled call names that return type. The type key
     * alone does not make the cast hold; the factory also checks the game object's class ({@code
     * NmsGameTests}).
     */
    private static final Map<String, String> TYPED_HANDLES =
            Map.ofEntries(
                    Map.entry("AbstractVillager", "npc.AbstractVillager"),
                    Map.entry("AreaEffectCloud", "AreaEffectCloud"),
                    Map.entry("ArmorStand", "decoration.ArmorStand"),
                    Map.entry("Arrow", "projectile.Arrow"),
                    Map.entry("Cod", "animal.Cod"),
                    Map.entry("Creeper", "monster.Creeper"),
                    Map.entry("Egg", "projectile.ThrownEgg"),
                    Map.entry("EnderCrystal", "boss.enderdragon.EndCrystal"),
                    Map.entry("EnderPearl", "projectile.ThrownEnderpearl"),
                    Map.entry("Enderman", "monster.EnderMan"),
                    Map.entry("ExperienceOrb", "ExperienceOrb"),
                    Map.entry("FallingBlock", "item.FallingBlockEntity"),
                    Map.entry("Firework", "projectile.FireworkRocketEntity"),
                    Map.entry("Fish", "animal.AbstractFish"),
                    Map.entry("FishHook", "projectile.FishingHook"),
                    Map.entry("GlowItemFrame", "decoration.GlowItemFrame"),
                    Map.entry("Item", "item.ItemEntity"),
                    Map.entry("ItemFrame", "decoration.ItemFrame"),
                    Map.entry("LargeFireball", "projectile.LargeFireball"),
                    Map.entry("Leash", "decoration.LeashFenceKnotEntity"),
                    Map.entry("MinecartChest", "vehicle.AbstractMinecartContainer"),
                    Map.entry("MinecartHopper", "vehicle.MinecartHopper"),
                    Map.entry("MinecartTNT", "vehicle.MinecartTNT"),
                    Map.entry("Painting", "decoration.Painting"),
                    Map.entry("Pig", "animal.Pig"),
                    Map.entry("PigZombie", "monster.ZombifiedPiglin"),
                    Map.entry("PufferFish", "animal.Pufferfish"),
                    Map.entry("Salmon", "animal.Salmon"),
                    Map.entry("SmallFireball", "projectile.SmallFireball"),
                    Map.entry("Snowball", "projectile.Snowball"),
                    Map.entry("Snowman", "animal.SnowGolem"),
                    Map.entry("SpectralArrow", "projectile.SpectralArrow"),
                    Map.entry("TNTPrimed", "item.PrimedTnt"),
                    Map.entry("Tadpole", "animal.frog.Tadpole"),
                    Map.entry("ThrownExpBottle", "projectile.ThrownExperienceBottle"),
                    Map.entry("ThrownPotion", "projectile.ThrownPotion"),
                    Map.entry("Trident", "projectile.ThrownTrident"),
                    Map.entry("TropicalFish", "animal.TropicalFish"),
                    Map.entry("Villager", "npc.Villager"),
                    Map.entry("WanderingTrader", "npc.WanderingTrader"),
                    Map.entry("Wither", "boss.wither.WitherBoss"));

    @Test
    void theClassesOfAnExactTypeHavePapersTypedHandle() throws Exception {
        for (var row : TYPED_HANDLES.entrySet()) {
            Class<?> type = load("org.bukkit.craftbukkit.entity.Craft" + row.getKey());
            assertThat(declaredHandles(type))
                    .as(row.getKey())
                    .contains("net.minecraft.world.entity." + row.getValue());
        }
    }

    /**
     * A mod's entity is wrapped by its shape, whatever its class is: none of those wrappers may
     * narrow {@code getHandle()}, or the cast would throw.
     */
    @Test
    void noWrapperOfAModsEntityNarrowsTheHandle() {
        var facade = new CraftFacadeImpl();
        for (var shape : dev.brms.eris.mc1211.paper.EntityShape.values()) {
            for (boolean living : new boolean[] {true, false}) {
                Class<?> wrapper = facade.wrapperClass("somemod:thing", shape, living);
                var handle =
                        living
                                ? net.minecraft.world.entity.LivingEntity.class
                                : net.minecraft.world.entity.Entity.class;
                assertThat(getHandle(wrapper).getReturnType())
                        .as(shape + " " + wrapper.getSimpleName())
                        .isEqualTo(handle);
            }
        }
    }

    private static java.lang.reflect.Method getHandle(Class<?> type) {
        try {
            return type.getMethod("getHandle");
        } catch (NoSuchMethodException e) {
            throw new AssertionError(e);
        }
    }

    /** The return types of every {@code getHandle()} the class declares, bridges included. */
    private static java.util.List<String> declaredHandles(Class<?> type) {
        return java.util.Arrays.stream(type.getDeclaredMethods())
                .filter(m -> m.getName().equals("getHandle") && m.getParameterCount() == 0)
                .map(m -> m.getReturnType().getName())
                .toList();
    }

    /** Paper's field of that name; Paper types it {@code CraftCommandMap}, which Eris has not. */
    @Test
    void craftServerDeclaresTheCommandMapField() throws Exception {
        Field field = load("org.bukkit.craftbukkit.CraftServer").getDeclaredField("commandMap");

        assertThat(Modifier.isPrivate(field.getModifiers())).isTrue();
        assertThat(Modifier.isFinal(field.getModifiers())).isTrue();
        assertThat(field.getType()).isEqualTo(org.bukkit.command.SimpleCommandMap.class);
    }

    /** The plain server declares these under Paper's names; the facade must not lose them. */
    @Test
    void craftServerDeclaresThePaperFieldsOfThePlainServer() throws Exception {
        Class<?> plain = load("dev.brms.eris.mc1211.paper.ErisServer");
        Class<?> craft = load("org.bukkit.craftbukkit.CraftServer");
        for (String name :
                new String[] {
                    "commandMap",
                    "bukkitVersion",
                    "logger",
                    "helpMap",
                    "messenger",
                    "pluginManager",
                    "scheduler"
                }) {
            assertThat(plain.getDeclaredField(name)).as(name).isNotNull();
            assertThat(craft.getDeclaredField(name)).as(name).isNotNull();
        }
    }

    @Test
    void humanEntityDeclaresThePermFieldLuckPermsReflectsOn() throws Exception {
        Field perm =
                load("org.bukkit.craftbukkit.entity.CraftHumanEntity").getDeclaredField("perm");

        assertThat(perm.getType()).isEqualTo(PermissibleBase.class);
        assertThat(Modifier.isStatic(perm.getModifiers())).isFalse();
        // Replaceable by reflection, and visible across threads.
        assertThat(Modifier.isFinal(perm.getModifiers())).isFalse();
        assertThat(Modifier.isVolatile(perm.getModifiers())).isTrue();
    }

    @Test
    void theBindingFindsTheFacadeThroughServiceLoader() {
        var providers = ServiceLoader.load(dev.brms.eris.mc1211.paper.CraftFacade.class, loader);

        assertThat(providers.stream().map(p -> p.type().getName()))
                .containsExactly("dev.brms.eris.craftbukkit.CraftFacadeImpl");
    }

    @Test
    void theBlockStateListPopulatorHasThePaperShapeFaweExtends() throws Exception {
        Class<?> populator = load("org.bukkit.craftbukkit.util.BlockStateListPopulator");
        Class<?> dummy = load("org.bukkit.craftbukkit.util.DummyGeneratorAccess");

        assertThat(Modifier.isPublic(populator.getModifiers())).isTrue();
        assertThat(Modifier.isFinal(populator.getModifiers())).isFalse();
        assertThat(populator.getSuperclass()).isEqualTo(dummy);
        assertThat(dummy.getDeclaredConstructor().getModifiers() & Modifier.PROTECTED).isNotZero();
        assertThat(populator.getConstructor(net.minecraft.world.level.LevelAccessor.class))
                .isNotNull();
        for (String name :
                new String[] {"updateList", "refreshTiles", "getBlocks", "getList", "getWorld"}) {
            assertThat(populator.getMethod(name)).as(name).isNotNull();
        }
    }

    /** SkinsRestorer probes this private method by name (ADR-035 item 2; Paper build 133). */
    @Test
    void craftPlayerDeclaresThePrivateRefreshPlayerPaperHas() throws Exception {
        var method =
                load("org.bukkit.craftbukkit.entity.CraftPlayer")
                        .getDeclaredMethod("refreshPlayer");

        assertThat(Modifier.isPrivate(method.getModifiers())).isTrue();
        assertThat(method.getReturnType()).isEqualTo(void.class);
        assertThat(method.getParameterCount()).isZero();
    }

    @Test
    void typedBlockDataIsACraftBlockData() throws Throwable {
        var classes = new CraftFacadeImpl().blockDataClasses();
        // The class definition needs no server; picking the traits of a key does.
        var define = classes.getClass().getDeclaredMethod("define", java.util.Set.class);
        define.setAccessible(true);
        Class<?> trait = load("dev.brms.eris.mc1211.paper.BlockDataClasses$Trait");
        Object stairs =
                java.util.Arrays.stream(trait.getEnumConstants())
                        .filter(c -> c.toString().equals("STAIRS"))
                        .findFirst()
                        .orElseThrow();
        var constructor =
                (java.lang.invoke.MethodHandle) define.invoke(classes, java.util.Set.of(stairs));
        Object data =
                constructor.invokeWithArguments(
                        null, "minecraft:oak_stairs[shape=inner_left]", null);
        assertThat(data).isInstanceOf(org.bukkit.craftbukkit.block.data.CraftBlockData.class);
        assertThat(((org.bukkit.block.data.type.Stairs) data).getShape())
                .isEqualTo(org.bukkit.block.data.type.Stairs.Shape.INNER_LEFT);
    }
}
