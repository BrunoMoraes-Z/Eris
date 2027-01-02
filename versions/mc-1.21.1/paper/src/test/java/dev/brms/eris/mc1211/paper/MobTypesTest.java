// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.EntityCategory;
import dev.brms.eris.bridge.EntityKind;
import dev.brms.eris.bridge.HorseBridge;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LocationRecord;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Bat;
import org.bukkit.entity.DragonFireball;
import org.bukkit.entity.ElderGuardian;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Evoker;
import org.bukkit.entity.Horse;
import org.bukkit.entity.Illusioner;
import org.bukkit.entity.MagmaCube;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Piglin;
import org.bukkit.entity.Raider;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Shulker;
import org.bukkit.entity.SkeletonHorse;
import org.bukkit.entity.Slime;
import org.bukkit.entity.Strider;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Turtle;
import org.bukkit.entity.Warden;
import org.bukkit.entity.Witch;
import org.bukkit.inventory.AbstractHorseInventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The mob types of ADR-071 track W2. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings({"deprecation", "removal"})
class MobTypesTest {

    private static final LocationRecord AT =
            new LocationRecord("minecraft:overworld", 2, 64, 2, 0, 0);

    private final FakeBridge game = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        binding =
                new PaperBinding(
                        game,
                        getClass().getClassLoader(),
                        Files.createDirectories(tmp.resolve("plugins")),
                        System.getLogger("eris-test"));
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private ErisServer server() {
        return (ErisServer) Bukkit.getServer();
    }

    private FakeWorlds.FakeLiving living(String key) {
        return new FakeWorlds.FakeLiving(game, key, AT);
    }

    private Entity wrap(FakeWorlds.FakeEntity entity) {
        return server().objects().entity(entity);
    }

    private record Row(String key, Class<?> type, EntityType expected) {}

    private static final List<Row> LIVING =
            List.of(
                    new Row("slime", Slime.class, EntityType.SLIME),
                    new Row("magma_cube", MagmaCube.class, EntityType.MAGMA_CUBE),
                    new Row("turtle", Turtle.class, EntityType.TURTLE),
                    new Row("witch", Witch.class, EntityType.WITCH),
                    new Row("warden", Warden.class, EntityType.WARDEN),
                    new Row("piglin", Piglin.class, EntityType.PIGLIN),
                    new Row("ender_dragon", EnderDragon.class, EntityType.ENDER_DRAGON),
                    new Row("sheep", Sheep.class, EntityType.SHEEP),
                    new Row("strider", Strider.class, EntityType.STRIDER),
                    new Row("shulker", Shulker.class, EntityType.SHULKER),
                    new Row("elder_guardian", ElderGuardian.class, EntityType.ELDER_GUARDIAN),
                    new Row("bat", Bat.class, EntityType.BAT),
                    new Row("evoker", Evoker.class, EntityType.EVOKER),
                    new Row("illusioner", Illusioner.class, EntityType.ILLUSIONER),
                    new Row("skeleton_horse", SkeletonHorse.class, EntityType.SKELETON_HORSE),
                    new Row("horse", AbstractHorse.class, EntityType.HORSE),
                    new Row("donkey", AbstractHorse.class, EntityType.DONKEY),
                    new Row("mule", AbstractHorse.class, EntityType.MULE),
                    new Row("zombie_horse", AbstractHorse.class, EntityType.ZOMBIE_HORSE),
                    new Row("llama", AbstractHorse.class, EntityType.LLAMA),
                    new Row("trader_llama", AbstractHorse.class, EntityType.TRADER_LLAMA),
                    new Row("camel", AbstractHorse.class, EntityType.CAMEL));

    @Test
    void eachTypeHasItsInterfaceItsEntityTypeAndTheAnnouncedClass() {
        for (Row row : LIVING) {
            String key = "minecraft:" + row.key();
            Entity wrapped = wrap(living(key));
            assertThat(wrapped).as(row.key()).isInstanceOf(row.type());
            assertThat(wrapped.getType()).isEqualTo(row.expected());
            assertThat(server().objects().wrapperClass(key, shape(key), true))
                    .as(row.key())
                    .isEqualTo(wrapped.getClass());
        }
        Entity ball = wrap(new FakeWorlds.FakeEntity(game, "minecraft:dragon_fireball", AT));
        assertThat(ball).isInstanceOf(DragonFireball.class);
        assertThat(ball.getType()).isEqualTo(EntityType.DRAGON_FIREBALL);
        assertThat(
                        server().objects()
                                .wrapperClass(
                                        "minecraft:dragon_fireball", EntityShape.PROJECTILE, false))
                .isEqualTo(ball.getClass());
    }

    private static EntityShape shape(String key) {
        return ErisObjects.fromApi(ErisEntity.typeOf(key).getEntityClass(), true);
    }

    @Test
    void theInterfacesAboveEachTypeHold() {
        assertThat(wrap(living("minecraft:magma_cube"))).isInstanceOf(Slime.class);
        assertThat(wrap(living("minecraft:witch"))).isInstanceOf(Raider.class);
        assertThat(wrap(living("minecraft:evoker"))).isInstanceOf(Raider.class);
        assertThat(wrap(living("minecraft:piglin")))
                .isInstanceOf(Monster.class)
                .isInstanceOf(InventoryHolder.class);
        assertThat(wrap(living("minecraft:sheep"))).isInstanceOf(Animals.class);
        assertThat(wrap(living("minecraft:horse")))
                .isInstanceOf(Tameable.class)
                .isInstanceOf(InventoryHolder.class)
                .isNotInstanceOf(Horse.class);
    }

    /** WorldGuard asks a strider for its saddle to tell whether a click would ride it. */
    @Test
    void aStriderAnswersForItsSaddle() {
        FakeWorlds.FakeLiving entity = living("minecraft:strider");
        Strider strider = (Strider) wrap(entity);
        assertThat(strider.hasSaddle()).isFalse();
        strider.setSaddle(true);
        assertThat(strider.hasSaddle()).isTrue();
    }

    @Test
    void aPiglinAndADragonFireballAnswerWhatNeedsNoContract() {
        FakeWorlds.FakeLiving entity = living("minecraft:piglin");
        Piglin piglin = (Piglin) wrap(entity);
        assertThat(piglin.isBaby()).isFalse();
        piglin.setBaby(true);
        assertThat(piglin.isBaby()).isTrue();
        piglin.setBaby(false);
        assertThat(piglin.isAdult()).isTrue();

        FakeWorlds.FakeEntity ball =
                new FakeWorlds.FakeEntity(game, "minecraft:dragon_fireball", AT);
        DragonFireball fireball = (DragonFireball) wrap(ball);
        assertThat(fireball.getYield()).isEqualTo(1.0F);
        assertThat(fireball.isIncendiary()).isTrue();
        fireball.setYield(0);
        assertThat(fireball.getDirection()).isEqualTo(fireball.getVelocity());
    }

    /** A mod's mob keeps the shape of its category; only an event about the vanilla type asks. */
    @Test
    void aModsSubclassIsNotGivenAWrongShape() {
        FakeWorlds.FakeLiving ooze = living("somemod:ooze");
        ooze.categoryOverride = EntityCategory.MONSTER;
        Entity own = wrap(ooze);
        assertThat(own).isInstanceOf(Monster.class).isNotInstanceOf(Slime.class);
        Slime asked = server().objects().typedEntity(ooze, Slime.class, "minecraft:slime");
        assertThat(asked).isNotNull().isNotSameAs(own);

        FakeWorlds.FakeEntity thing = new FakeWorlds.FakeEntity(game, "somemod:thing", AT);
        thing.categoryOverride = EntityCategory.OTHER;
        assertThat(server().objects().typedEntity(thing, Slime.class, "minecraft:slime")).isNull();
    }

    /** The game class decides a mod's horse, whatever its category says. */
    @Test
    void aModsHorseIsAnAbstractHorseWhateverItsCategory() {
        for (EntityCategory category :
                List.of(EntityCategory.ANIMAL, EntityCategory.MONSTER, EntityCategory.OTHER)) {
            FakeWorlds.FakeLiving steed = living("somemod:steed_" + category.name().length());
            steed.categoryOverride = category;
            steed.kind = EntityKind.HORSE;
            assertThat(wrap(steed)).as(category.name()).isInstanceOf(AbstractHorse.class);
        }
    }

    @Test
    void aSpawnByClassIsAllowedExactlyForTheTypesWhoseOwnSettersAnswer() {
        World world = Bukkit.getWorld("world");
        Location at = new Location(world, 0, 64, 0);
        List<String> allowed = new ArrayList<>();
        // The experience orb is left out until the platform writes its value (ADR-071 G3).
        for (Class<? extends Entity> type :
                List.<Class<? extends Entity>>of(
                        org.bukkit.entity.Villager.class,
                        org.bukkit.entity.WanderingTrader.class,
                        org.bukkit.entity.Cod.class,
                        org.bukkit.entity.Salmon.class,
                        org.bukkit.entity.TropicalFish.class,
                        org.bukkit.entity.PufferFish.class,
                        org.bukkit.entity.Tadpole.class,
                        Slime.class,
                        MagmaCube.class,
                        Turtle.class,
                        Witch.class,
                        Warden.class,
                        Piglin.class,
                        EnderDragon.class,
                        DragonFireball.class,
                        Sheep.class,
                        Strider.class,
                        Shulker.class,
                        ElderGuardian.class,
                        Bat.class,
                        Evoker.class,
                        Illusioner.class,
                        SkeletonHorse.class)) {
            List<String> missing = missingSetters(type);
            int before = world.getEntities().size();
            if (missing.isEmpty()) {
                assertThat(world.spawn(at, type)).isInstanceOf(type);
                assertThat(world.getEntities()).hasSize(before + 1);
                allowed.add(type.getSimpleName());
            } else {
                assertThatThrownBy(() -> world.spawn(at, type))
                        .as(type.getSimpleName() + " lacks " + missing)
                        .isInstanceOf(UnsupportedOperationException.class);
                assertThat(world.getEntities()).hasSize(before);
            }
        }
        assertThat(allowed)
                .contains("Slime", "MagmaCube", "Sheep", "Shulker", "Piglin", "EnderDragon");
    }

    /**
     * Interfaces whose gaps do not count, because Eris spawns other types of them by class already
     * (ADR-072 section 5).
     */
    private static final java.util.Set<Class<?>> FAMILIES =
            java.util.Set.of(
                    Entity.class,
                    org.bukkit.entity.LivingEntity.class,
                    org.bukkit.entity.Mob.class,
                    org.bukkit.entity.Creature.class,
                    org.bukkit.entity.Monster.class,
                    org.bukkit.entity.Animals.class,
                    org.bukkit.entity.Ageable.class,
                    org.bukkit.entity.Breedable.class,
                    org.bukkit.entity.Tameable.class,
                    org.bukkit.entity.Projectile.class);

    /** Setters a spawn may live without: what fights and moves, and the dragon's podium. */
    private static final java.util.Set<String> ACCEPTED =
            java.util.Set.of("setChargingAttack", "setPodium");

    /** The setters of the type's own interfaces that come from a generated stub, so they throw. */
    private List<String> missingSetters(Class<? extends Entity> type) {
        String key = "minecraft:" + keyOf(type);
        Class<?> wrapper =
                wrap(org.bukkit.entity.LivingEntity.class.isAssignableFrom(type)
                                ? living(key)
                                : new FakeWorlds.FakeEntity(game, key, AT))
                        .getClass();
        List<String> missing = new ArrayList<>();
        for (java.lang.reflect.Method method : type.getMethods()) {
            if (!method.getName().startsWith("set")
                    || ACCEPTED.contains(method.getName())
                    || FAMILIES.stream()
                            .anyMatch(family ->
                                    method.getDeclaringClass().isAssignableFrom(family))) {
                continue;
            }
            try {
                Class<?> body =
                        wrapper.getMethod(method.getName(), method.getParameterTypes())
                                .getDeclaringClass();
                if (body.getSimpleName().startsWith("Unsupported")) {
                    missing.add(method.getName());
                }
            } catch (NoSuchMethodException e) {
                throw new AssertionError(e);
            }
        }
        return missing;
    }

    private static String keyOf(Class<? extends Entity> type) {
        for (org.bukkit.entity.EntityType candidate : org.bukkit.entity.EntityType.values()) {
            if (candidate.getEntityClass() == type) {
                return candidate.getKey().getKey();
            }
        }
        throw new AssertionError("no type for " + type);
    }

    /** Its value and count are carried (ADR-071 G3), so a plugin spawns it by class. */
    @Test
    void anExperienceOrbIsSpawnedByClass() {
        World world = Bukkit.getWorld("world");
        Location at = new Location(world, 0, 64, 0);

        org.bukkit.entity.ExperienceOrb orb =
                world.spawn(
                        at, org.bukkit.entity.ExperienceOrb.class, made -> made.setExperience(11));

        assertThat(orb.getExperience()).isEqualTo(11);
        assertThat(world.getEntities()).contains(orb);
        orb.remove();
    }

    /** The members of each type, called with plain arguments, as a listener might. */
    @Test
    void noReadOfATypePluginsRecogniseThrows() throws Exception {
        List<Row> types = new ArrayList<>(LIVING);
        for (String fish : List.of("cod", "salmon", "tropical_fish", "pufferfish", "tadpole")) {
            types.add(new Row(fish, null, ErisEntity.typeOf("minecraft:" + fish)));
        }
        for (String key : List.of("villager", "wandering_trader", "zombified_piglin")) {
            types.add(new Row(key, null, ErisEntity.typeOf("minecraft:" + key)));
        }
        List<String> thrown = new ArrayList<>();
        for (Row row : types) {
            FakeWorlds.FakeLiving living = living("minecraft:" + row.key());
            Class<?> type = row.type() != null ? row.type() : row.expected().getEntityClass();
            if (AbstractHorse.class.isAssignableFrom(type)) {
                living.horse = new Horsey(new FakeItems.FakeInventory(game, 2, null));
            }
            readAll(wrap(living), type, thrown);
        }
        for (String key :
                List.of("experience_orb", "dragon_fireball", "fireball", "small_fireball", "tnt")) {
            Entity wrapped = wrap(new FakeWorlds.FakeEntity(game, "minecraft:" + key, AT));
            readAll(wrapped, ErisEntity.typeOf("minecraft:" + key).getEntityClass(), thrown);
        }
        assertThat(thrown.stream().map(line -> line.substring(0, line.indexOf(':'))))
                .containsExactlyInAnyOrder(
                        "TropicalFish#getBodyColor",
                        "TropicalFish#getPattern",
                        "TropicalFish#getPatternColor",
                        "Villager#getProfession",
                        "Villager#getVillagerExperience",
                        "Villager#getVillagerLevel",
                        "Villager#getVillagerType");
    }

    /** Members every entity or mob shares are left out: they are not of the type. */
    private static final java.util.Set<String> SHARED =
            java.util.Set.of(
                    "Entity",
                    "LivingEntity",
                    "Damageable",
                    "Metadatable",
                    "CommandSender",
                    "PersistentDataHolder",
                    "Attributable",
                    "ProjectileSource",
                    "Mob",
                    "Audience",
                    "Permissible",
                    "ServerOperator",
                    "HoverEventSource",
                    "Identified",
                    "Pointered",
                    "Emitter",
                    "Frictional",
                    "Lootable",
                    "Leashable",
                    "Nameable",
                    "Keyed",
                    "Translatable");

    /** Paper throws too, or the ADR leaves it unsupported. */
    private static final java.util.Set<String> EXPECTED =
            java.util.Set.of(
                    "getConversionTime",
                    "getPodium",
                    "getRecipe"); // an index out of range, as Paper

    private static void readAll(Entity wrapper, Class<?> type, List<String> thrown) {
        for (var method : type.getMethods()) {
            String name = method.getName();
            boolean read =
                    name.startsWith("get")
                            || name.startsWith("is")
                            || name.startsWith("has")
                            || name.startsWith("can");
            if (!read
                    || method.isDefault()
                    || java.lang.reflect.Modifier.isStatic(method.getModifiers())
                    || SHARED.contains(method.getDeclaringClass().getSimpleName())
                    || EXPECTED.contains(name)) {
                continue;
            }
            Object[] args = new Object[method.getParameterCount()];
            for (int i = 0; i < args.length; i++) {
                Class<?> parameter = method.getParameterTypes()[i];
                args[i] = parameter == java.util.UUID.class ? java.util.UUID.randomUUID() : null;
                if (parameter == Material.class) {
                    args[i] = Material.STONE;
                }
                if (parameter == int.class) {
                    args[i] = 0;
                }
            }
            try {
                method.invoke(wrapper, args);
            } catch (java.lang.reflect.InvocationTargetException e) {
                thrown.add(type.getSimpleName() + "#" + name + ": " + e.getCause());
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
        }
    }

    @Test
    void theMobViewsAreReadAndWritten() {
        FakeWorlds.FakeLiving entity = living("minecraft:slime");
        var slime = new FakeWorlds.FakeSlime(game);
        entity.slime = slime;
        Slime wrapped = (Slime) wrap(entity);
        wrapped.setSize(3);
        assertThat(wrapped.getSize()).isEqualTo(3);

        FakeWorlds.FakeLiving wool = living("minecraft:sheep");
        wool.sheep = new FakeWorlds.FakeSheep(game);
        Sheep sheep = (Sheep) wrap(wool);
        sheep.setColor(org.bukkit.DyeColor.LIGHT_BLUE);
        sheep.setSheared(true);
        assertThat(sheep.getColor()).isEqualTo(org.bukkit.DyeColor.LIGHT_BLUE);
        assertThat(sheep.isSheared()).isTrue();
        assertThat(sheep.readyToBeSheared()).isFalse();

        Sheep bare = (Sheep) wrap(living("minecraft:sheep"));
        assertThat(bare.getColor()).isEqualTo(org.bukkit.DyeColor.WHITE);
        bare.setColor(org.bukkit.DyeColor.RED);
        assertThat(((Slime) wrap(living("minecraft:slime"))).getSize()).isEqualTo(1);
    }

    /** With no view an added item is a leftover, never lost. */
    @Test
    void aPiglinWithoutACarriedViewKeepsNothing() {
        var piglin = (Piglin) wrap(living("minecraft:piglin"));
        var inventory = piglin.getInventory();
        assertThat(inventory.getSize()).isZero();
        assertThat(inventory.getHolder()).isSameAs(piglin);
        assertThat(inventory.addItem(new ItemStack(Material.DIAMOND))).hasSize(1);
    }

    /** A horse bridge over plain fields. */
    private static final class Horsey implements HorseBridge {
        private final InventoryBridge view;
        private int temper = 5;
        private int maxTemper = 100;
        private double jump = 0.7;
        private boolean grazing;
        private boolean rearing;
        private boolean open;

        Horsey(InventoryBridge view) {
            this.view = view;
        }

        @Override
        public Breed breed() {
            return Breed.ZOMBIE_HORSE;
        }

        @Override
        public int domestication() {
            return temper;
        }

        @Override
        public void setDomestication(int value) {
            temper = value;
        }

        @Override
        public int maxDomestication() {
            return maxTemper;
        }

        @Override
        public void setMaxDomestication(int max) {
            maxTemper = max;
        }

        @Override
        public double jumpStrength() {
            return jump;
        }

        @Override
        public void setJumpStrength(double strength) {
            jump = strength;
        }

        @Override
        public boolean grazing() {
            return grazing;
        }

        @Override
        public void setGrazing(boolean value) {
            grazing = value;
        }

        @Override
        public boolean rearing() {
            return rearing;
        }

        @Override
        public void setRearing(boolean value) {
            rearing = value;
        }

        @Override
        public boolean mouthOpen() {
            return open;
        }

        @Override
        public void setMouthOpen(boolean value) {
            open = value;
        }

        @Override
        public InventoryBridge inventory() {
            return view;
        }
    }

    @Test
    void theHorseMembersAnswerFromTheBridgeAndCheckTheirArguments() {
        FakeWorlds.FakeLiving entity = living("minecraft:zombie_horse");
        var slots = new FakeItems.FakeInventory(game, 2, null);
        InventoryBridge view =
                (InventoryBridge)
                        Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {InventoryBridge.class},
                                (proxy, method, args) ->
                                        switch (method.getName()) {
                                            case "holderEntity" -> Optional.of(entity);
                                            case "hashCode" -> System.identityHashCode(proxy);
                                            case "equals" -> proxy == args[0];
                                            default -> method.invoke(slots, args);
                                        });
        entity.horse = new Horsey(view);
        AbstractHorse horse = (AbstractHorse) wrap(entity);

        assertThat(horse.getVariant()).isEqualTo(Horse.Variant.UNDEAD_HORSE);
        assertThat(horse.getDomestication()).isEqualTo(5);
        horse.setDomestication(100);
        assertThat(horse.getDomestication()).isEqualTo(100);
        assertThatThrownBy(() -> horse.setDomestication(101))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> horse.setMaxDomestication(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> horse.setJumpStrength(-0.1))
                .isInstanceOf(IllegalArgumentException.class);
        horse.setJumpStrength(1.5);
        assertThat(horse.getJumpStrength()).isEqualTo(1.5);
        horse.setEatingGrass(true);
        assertThat(horse.isEatingHaystack()).isTrue();
        horse.setRearing(true);
        horse.setEating(true);
        assertThat(horse.isRearing()).isTrue();
        assertThat(horse.isEating()).isTrue();

        AbstractHorseInventory inventory = horse.getInventory();
        assertThat(inventory.getHolder()).isSameAs(horse);
        inventory.setSaddle(new ItemStack(Material.SADDLE));
        assertThat(inventory.getSaddle().getType()).isEqualTo(Material.SADDLE);
        assertThat(view.get(0)).isEqualTo(ItemSnapshot.of("minecraft:saddle", 1));
        assertThat(server().objects().inventory(view)).isSameAs(inventory);
        assertThat(inventory).isInstanceOf(org.bukkit.inventory.SaddledHorseInventory.class);
        assertThat(inventory.getContents()).hasSize(2);
    }
}
