// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.bridge.EntityOrigin;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.Vec3d;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Pig;
import org.bukkit.entity.Zombie;
import org.bukkit.entity.minecart.StorageMinecart;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * The passenger, origin and spawn calls on a server without the CraftBukkit facade, against the
 * fake bridge; the checks and messages are Paper 1.21.1 build 133's (read with {@code javap}).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings("deprecation") // the legacy calls plugins make
class EntityCallsTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private Plugin plugin;
    private final Listener listener = new Listener() {};
    private final List<String> seen = new ArrayList<>();

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = Files.createDirectories(tmp.resolve("plugins"));
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        plugin = Bukkit.getPluginManager().getPlugin("Hello");
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    @BeforeEach
    void listen() {
        HandlerList.unregisterAll(listener);
        seen.clear();
        Bukkit.getPluginManager()
                .registerEvent(
                        CreatureSpawnEvent.class,
                        listener,
                        EventPriority.NORMAL,
                        (l, event) -> {
                            CreatureSpawnEvent spawn = (CreatureSpawnEvent) event;
                            seen.add(spawn.getSpawnReason() + " " + spawn.getEntity().getName());
                        },
                        plugin);
    }

    private World world() {
        return Bukkit.getWorlds().get(0);
    }

    private Location where() {
        return new Location(world(), 1, 65, 1);
    }

    private FakeWorlds.FakeLiving fake(String type) {
        return new FakeWorlds.FakeLiving(
                bridge, type, new LocationRecord("minecraft:overworld", 1, 65, 1, 0, 0));
    }

    private Entity wrap(FakeWorlds.FakeEntity entity) {
        return ((ErisServer) Bukkit.getServer()).objects().entity(entity);
    }

    /** A full collection, proven by a control object that nothing holds. */
    private static void collect() {
        WeakReference<Object> control = new WeakReference<>(new Object());
        for (int i = 0; i < 100 && control.get() != null; i++) {
            System.gc();
        }
        assertThat(control.get()).isNull();
    }

    private int spawned() {
        return bridge.worlds.world("minecraft:overworld").entities.size();
    }

    @Test
    void theGameEntityKeepsItsWrapperAcrossACollection() {
        FakeWorlds.FakeLiving zombie = fake("minecraft:zombie");
        WeakReference<Entity> first = new WeakReference<>(wrap(zombie));
        collect();
        assertThat(first.get()).isNotNull().isSameAs(wrap(zombie));
    }

    @Test
    void aKnownWrapperIsRetainedByTheObjectOfEveryLookup() {
        FakeWorlds.FakeLiving zombie = fake("minecraft:zombie");
        Entity first = wrap(zombie);
        zombie.wrapper = null; // the new object of a reload holds nothing yet
        assertThat(wrap(zombie)).isSameAs(first);
        assertThat(zombie.wrapper).isSameAs(first);
    }

    @Test
    void theWrapperIsCollectedWithItsEntity() {
        List<WeakReference<?>> gone = lookUpAndRemove();
        collect();
        assertThat(gone).allSatisfy(reference -> assertThat(reference.get()).isNull());
    }

    private List<WeakReference<?>> lookUpAndRemove() {
        FakeWorlds.FakeLiving zombie = fake("minecraft:zombie");
        Entity wrapper = wrap(zombie);
        bridge.worlds.world("minecraft:overworld").entities.remove(zombie);
        return List.of(new WeakReference<>(zombie), new WeakReference<>(wrapper));
    }

    @Test
    void anotherTypeUnderTheSameUuidGetsItsOwnWrapper() {
        UUID uuid = UUID.randomUUID();
        LocationRecord at = new LocationRecord("minecraft:overworld", 1, 65, 1, 0, 0);
        Entity zombie = wrap(new FakeWorlds.FakeLiving("minecraft:zombie", uuid, at));
        FakeWorlds.FakeLiving second = new FakeWorlds.FakeLiving("minecraft:pig", uuid, at);
        Entity pig = wrap(second);
        assertThat(pig).isNotSameAs(zombie).isInstanceOf(Pig.class);
        assertThat(wrap(second)).isSameAs(pig);
        assertThat(second.wrapper).isSameAs(pig);
    }

    @Test
    void anUnrecordedOriginIsNull() {
        assertThat(wrap(fake("minecraft:zombie")).getOrigin()).isNull();
        assertThat(wrap(fake("minecraft:tnt")).getOrigin()).isNull();
    }

    @Test
    void theOriginIsTheBridgesInItsSavedWorld() {
        FakeWorlds.FakeLiving zombie = fake("minecraft:zombie");
        var nether = bridge.worlds.world("minecraft:the_nether");
        zombie.origin = new EntityOrigin(new Vec3d(3, 4, 5), nether.uuid);

        assertThat(wrap(zombie).getOrigin())
                .isEqualTo(new Location(Bukkit.getWorld(nether.uuid), 3, 4, 5));

        zombie.origin = new EntityOrigin(new Vec3d(3, 4, 5), UUID.randomUUID());
        assertThat(wrap(zombie).getOrigin().getWorld()).isNull();
        assertThat(wrap(zombie).getOrigin().getX()).isEqualTo(3);
    }

    @Test
    void anAnimalKeepsItsAgeUnlessBabyOrAdultWouldChange() {
        FakeWorlds.FakeLiving cow = fake("minecraft:cow");
        Ageable ageable = (Ageable) wrap(cow);
        cow.age = 100;

        ageable.setAdult();
        assertThat(ageable.getAge()).isEqualTo(100);
        assertThat(ageable.canBreed()).isFalse();
        ageable.setBaby();
        assertThat(ageable.getAge()).isEqualTo(-24000);
        cow.age = -10;
        ageable.setBaby();
        ageable.setBreed(false);
        assertThat(ageable.getAge()).isEqualTo(-10);
        ageable.setAdult();
        ageable.setBreed(false);
        assertThat(ageable.getAge()).isEqualTo(6000);
        ageable.setBreed(true);
        assertThat(ageable.canBreed()).isTrue();
        assertThat(ageable.getAgeLock()).isFalse();
        ageable.setAgeLock(false);
        assertThatThrownBy(() -> ageable.setAgeLock(true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void aMonsterOnlyHasABabyFlagAndNoBreeding() {
        FakeWorlds.FakeLiving zombie = fake("minecraft:zombie");
        Ageable ageable = (Ageable) wrap(zombie);

        ageable.setBaby();
        assertThat(zombie.age).isEqualTo(-1);
        assertThat(ageable.isAdult()).isFalse();
        ageable.setBreed(true);
        ageable.setAgeLock(true);
        assertThat(ageable.canBreed()).isFalse();
        assertThat(ageable.getAgeLock()).isFalse();
        ageable.setAdult();
        assertThat(zombie.age).isZero();
    }

    @Test
    void onlyTheAgeableShapesAreAgeable() {
        for (String type : List.of("villager", "wandering_trader", "wolf", "piglin", "zoglin")) {
            assertThat(wrap(fake("minecraft:" + type))).as(type).isInstanceOf(Ageable.class);
        }
        for (String type : List.of("creeper", "slime", "armor_stand")) {
            assertThat(wrap(fake("minecraft:" + type))).as(type).isNotInstanceOf(Ageable.class);
        }
    }

    private static org.bukkit.loot.LootTable table(String key) {
        return new ErisLootTable(org.bukkit.NamespacedKey.fromString(key));
    }

    @Test
    void aMobsTableAndSeedAreWrittenApart() {
        FakeWorlds.FakeLiving slime = fake("minecraft:slime");
        slime.entityLoot = new BlockLoot("minecraft:entities/slime", 7);
        Mob mob = (Mob) wrap(slime);

        assertThat(mob.getLootTable().getKey().toString()).isEqualTo("minecraft:entities/slime");
        assertThat(mob.getSeed()).isEqualTo(7);
        mob.setSeed(9);
        mob.setLootTable(table("minecraft:chests/igloo_chest"));
        mob.setLootTable(null, 3);
        assertThat(slime.lootWrites)
                .containsExactly(
                        "seed 9", "table minecraft:chests/igloo_chest", "table null", "seed 3");
    }

    @Test
    void aMinecartWithItemsRefusesATableAndKeepsItsSeed() {
        FakeWorlds.FakeEntity cart = entity("minecraft:chest_minecart");
        cart.entityLoot = new BlockLoot(null, 1);
        cart.holdsItems = true;
        StorageMinecart minecart = (StorageMinecart) wrap(cart);

        assertThatThrownBy(() -> minecart.setLootTable(table("minecraft:chests/igloo_chest"), 5))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(cart.lootWrites).isEmpty();
        minecart.clearLootTable();
        minecart.setSeed(4);
        assertThat(minecart.getSeed()).isEqualTo(4);
        assertThat(minecart.hasLootTable()).isFalse();
        assertThat(minecart.getEntity()).isSameAs(minecart);

        cart.holdsItems = false;
        minecart.setLootTable(table("minecraft:chests/igloo_chest"));
        assertThat(minecart.getSeed()).isEqualTo(4);
        assertThat(minecart.getLootTable().getKey().toString())
                .isEqualTo("minecraft:chests/igloo_chest");
    }

    @Test
    void theContainerCartsNameTheirMinecartMaterial() {
        assertThat(
                        ((StorageMinecart) wrap(entity("minecraft:chest_minecart")))
                                .getMinecartMaterial())
                .isEqualTo(org.bukkit.Material.CHEST_MINECART);
        assertThat(
                        ((org.bukkit.entity.minecart.HopperMinecart)
                                        wrap(entity("minecraft:hopper_minecart")))
                                .getMinecartMaterial())
                .isEqualTo(org.bukkit.Material.HOPPER_MINECART);
    }

    private FakeWorlds.FakeEntity entity(String type) {
        return new FakeWorlds.FakeEntity(
                bridge, type, new LocationRecord("minecraft:overworld", 1, 65, 1, 0, 0));
    }

    @Test
    void thePassengerWritesCheckTheirArgumentsAsPaper() {
        Entity pig = wrap(fake("minecraft:pig"));

        assertThatThrownBy(() -> pig.addPassenger(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Entity passenger cannot be null");
        assertThatThrownBy(() -> pig.removePassenger(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Entity passenger cannot be null");
        assertThatThrownBy(() -> pig.addPassenger(pig)).hasMessage("Entity cannot ride itself.");
        assertThatThrownBy(() -> pig.setPassenger(pig)).hasMessage("Entity cannot ride itself.");
        assertThat(pig.setPassenger(null)).isFalse();
    }

    @Test
    void setPassengerEjectsThenRidesWithoutForceAndAddPassengerForces() {
        bridge.worlds.rides.clear();
        FakeWorlds.FakeLiving vehicle = fake("minecraft:slime");
        FakeWorlds.FakeLiving old = fake("minecraft:zombie");
        vehicle.passengers.add(old);
        old.vehicle = vehicle;

        assertThat(wrap(vehicle).setPassenger(wrap(fake("minecraft:pig")))).isTrue();
        assertThat(vehicle.passengers).doesNotContain(old);
        assertThat(wrap(vehicle).addPassenger(wrap(fake("minecraft:cow")))).isTrue();
        assertThat(wrap(vehicle).removePassenger(wrap(old))).isTrue();

        assertThat(bridge.worlds.rides)
                .containsExactly(
                        "ride minecraft:pig on minecraft:slime false",
                        "ride minecraft:cow on minecraft:slime true",
                        "stop minecraft:zombie");
    }

    @Test
    void anEntityOutsideTheWorldNeitherRidesNorIsRidden() {
        FakeWorlds.FakeLiving vehicle = fake("minecraft:pig");
        FakeWorlds.FakeLiving rider = fake("minecraft:zombie");
        vehicle.passengers.add(rider);
        rider.vehicle = vehicle;
        FakeWorlds.FakeLiving gone = fake("minecraft:cow");
        Entity goneEntity = wrap(gone);
        goneEntity.remove();

        assertThat(wrap(vehicle).setPassenger(goneEntity)).isFalse();
        assertThat(wrap(vehicle).addPassenger(goneEntity)).isFalse();
        assertThat(goneEntity.addPassenger(wrap(rider))).isFalse();
        // A refused setPassenger ejects nobody.
        assertThat(vehicle.passengers).containsExactly(rider);
    }

    @Test
    void removePassengerTakesOnlyThatPassengerOffWhateverItRides() {
        FakeWorlds.FakeLiving vehicle = fake("minecraft:pig");
        FakeWorlds.FakeLiving first = fake("minecraft:zombie");
        FakeWorlds.FakeLiving second = fake("minecraft:zombie");
        vehicle.passengers.add(first);
        vehicle.passengers.add(second);
        first.vehicle = vehicle;
        second.vehicle = vehicle;

        assertThat(wrap(fake("minecraft:cow")).removePassenger(wrap(first))).isTrue();

        assertThat(vehicle.passengers).containsExactly(second);
    }

    private void onSpawn(java.util.function.Consumer<CreatureSpawnEvent> action) {
        HandlerList.unregisterAll(listener);
        Bukkit.getPluginManager()
                .registerEvent(
                        CreatureSpawnEvent.class,
                        listener,
                        EventPriority.NORMAL,
                        (l, event) -> action.accept((CreatureSpawnEvent) event),
                        plugin);
    }

    /** Mounts the entity on the way in, both ways, as a plugin may before it is added. */
    private void mountBothWays(Entity spawning, Entity vehicle, Entity rider) {
        assertThat(vehicle.addPassenger(spawning)).isTrue();
        assertThat(spawning.addPassenger(rider)).isTrue();
    }

    private void assertNothingAttached(
            Entity refused, FakeWorlds.FakeLiving vehicle, FakeWorlds.FakeLiving rider) {
        assertThat(vehicle.passengers).isEmpty();
        assertThat(rider.vehicle).isNull();
        // And nothing can be attached afterwards, in either direction.
        assertThat(wrap(vehicle).addPassenger(refused)).isFalse();
        assertThat(refused.addPassenger(wrap(rider))).isFalse();
        assertThat(refused.setPassenger(wrap(rider))).isFalse();
        assertThat(vehicle.passengers).isEmpty();
        assertThat(rider.vehicle).isNull();
    }

    @Test
    void aCancelledSpawnKeepsNoMount() {
        FakeWorlds.FakeLiving horse = fake("minecraft:horse");
        FakeWorlds.FakeLiving pig = fake("minecraft:pig");
        onSpawn(event -> {
            mountBothWays(event.getEntity(), wrap(horse), wrap(pig));
            event.setCancelled(true);
        });

        Entity refused = world().spawn(where(), ArmorStand.class);

        assertNothingAttached(refused, horse, pig);
    }

    @Test
    void aSpawnFunctionThatThrowsKeepsNoMount() {
        FakeWorlds.FakeLiving horse = fake("minecraft:horse");
        FakeWorlds.FakeLiving pig = fake("minecraft:pig");
        List<Entity> given = new ArrayList<>();
        onSpawn(event -> {});

        assertThatThrownBy(() ->
                        world().spawn(
                                        where(),
                                        ArmorStand.class,
                                        stand -> {
                                            given.add(stand);
                                            mountBothWays(stand, wrap(horse), wrap(pig));
                                            throw new IllegalStateException("boom");
                                        }))
                .hasMessage("boom");

        assertNothingAttached(given.get(0), horse, pig);
    }

    @Test
    void anAcceptedSpawnKeepsItsMounts() {
        FakeWorlds.FakeLiving horse = fake("minecraft:horse");
        FakeWorlds.FakeLiving zombie = fake("minecraft:zombie");
        onSpawn(event -> assertThat(wrap(horse).addPassenger(event.getEntity())).isTrue());
        bridge.worlds.world("minecraft:overworld").entities.remove(zombie);

        bridge.entitySpawn.fire(new EntitySpawn(zombie, false));

        assertThat(horse.passengers).containsExactly(zombie);
    }

    @Test
    void aModsVetoUndoesOnlyWhatPluginsMounted() {
        FakeWorlds.FakeLiving jockey = fake("minecraft:skeleton");
        FakeWorlds.FakeLiving spider = fake("minecraft:spider");
        FakeWorlds.FakeLiving horse = fake("minecraft:horse");
        jockey.vehicle = spider;
        spider.passengers.add(jockey);
        onSpawn(event -> assertThat(wrap(horse).addPassenger(event.getEntity())).isTrue());
        bridge.worlds.world("minecraft:overworld").entities.remove(spider);

        bridge.entitySpawn.fire(new EntitySpawn(spider, false, true));

        assertThat(horse.passengers).isEmpty();
        assertThat(spider.passengers).containsExactly(jockey);
    }

    @Test
    void theFunctionRunsBeforeTheSpawnEvent() {
        Entity entity =
                world().spawnEntity(
                                where(),
                                EntityType.ARMOR_STAND,
                                SpawnReason.COMMAND,
                                e -> e.setCustomName("Sign"));

        assertThat(entity.getCustomName()).isEqualTo("Sign");
        assertThat(seen).containsExactly("COMMAND Sign");
    }

    @Test
    void everyClassOverloadSpawnsAWrapperOfTheClass() {
        List<Entity> in = new ArrayList<>();
        World world = world();

        in.add(world.spawn(where(), ArmorStand.class));
        in.add(world.spawn(where(), ArmorStand.class, e -> {}));
        in.add(world.spawn(where(), ArmorStand.class, SpawnReason.CUSTOM));
        in.add(world.spawn(where(), ArmorStand.class, SpawnReason.CUSTOM, e -> {}));
        in.add(world.spawn(where(), ArmorStand.class, false, e -> {}));
        in.add(world.spawn(where(), ArmorStand.class, SpawnReason.CUSTOM, false, e -> {}));
        in.add(world.spawnEntity(where(), EntityType.ARMOR_STAND, false));

        assertThat(in).allSatisfy(e -> assertThat(e).isInstanceOf(ArmorStand.class));
        assertThat(seen).hasSize(7);
    }

    @Test
    void theFunctionSeesAnEntityThatIsNotInTheWorldYetAndItIsAddedOnce() {
        var overworld = bridge.worlds.world("minecraft:overworld");
        overworld.created.clear();
        List<Boolean> inWorld = new ArrayList<>();

        Entity entity = world().spawn(where(), ArmorStand.class, e -> inWorld.add(e.isInWorld()));

        assertThat(inWorld).containsExactly(false);
        assertThat(entity.isInWorld()).isTrue();
        assertThat(overworld.entities)
                .filteredOn(e -> e.uuid().equals(entity.getUniqueId()))
                .hasSize(1);
        world().spawnEntity(where(), EntityType.ZOMBIE, false);
        assertThat(overworld.created)
                .containsExactly("minecraft:armor_stand true", "minecraft:zombie false");
    }

    @Test
    void anEntityItsOwnFunctionAlreadyAddedAsARiderStaysAddedAndMounted() {
        var overworld = bridge.worlds.world("minecraft:overworld");
        List<Entity> vehicle = new ArrayList<>();

        Entity rider =
                world().spawn(
                                where(),
                                ArmorStand.class,
                                e ->
                                        vehicle.add(
                                                world().spawn(
                                                                where(),
                                                                ArmorStand.class,
                                                                v ->
                                                                        assertThat(
                                                                                        v
                                                                                                .addPassenger(
                                                                                                        e))
                                                                                .isTrue())));

        assertThat(rider.isValid()).isTrue();
        assertThat(rider.isInWorld()).isTrue();
        assertThat(vehicle.get(0).getPassengers()).containsExactly(rider);
        assertThat(overworld.entities)
                .filteredOn(e -> e.uuid().equals(rider.getUniqueId()))
                .hasSize(1);
    }

    @Test
    void anAddTheGameRefusesAfterTheHookKeepsNoMount() {
        FakeWorlds.FakeLiving horse = fake("minecraft:horse");
        FakeWorlds.FakeLiving pig = fake("minecraft:pig");
        var overworld = bridge.worlds.world("minecraft:overworld");
        onSpawn(event -> mountBothWays(event.getEntity(), wrap(horse), wrap(pig)));
        overworld.refusesAdds = true;
        try {
            Entity refused = world().spawn(where(), ArmorStand.class, e -> {});

            assertThat(refused.isValid()).isFalse();
            assertNothingAttached(refused, horse, pig);
        } finally {
            overworld.refusesAdds = false;
        }
    }

    @Test
    void mountsTheFunctionMadeSurviveTheSpawnHook() {
        FakeWorlds.FakeLiving horse = fake("minecraft:horse");
        FakeWorlds.FakeLiving pig = fake("minecraft:pig");
        onSpawn(event -> {});

        Entity stand =
                world().spawn(
                                where(),
                                ArmorStand.class,
                                e -> mountBothWays(e, wrap(horse), wrap(pig)));

        assertThat(horse.passengers).extracting(e -> e.uuid).containsExactly(stand.getUniqueId());
        assertThat(pig.vehicle.uuid).isEqualTo(stand.getUniqueId());
    }

    @Test
    void aMountTheFunctionMadeIsUndoneWhenThePluginCancels() {
        FakeWorlds.FakeLiving horse = fake("minecraft:horse");
        FakeWorlds.FakeLiving pig = fake("minecraft:pig");
        onSpawn(event -> event.setCancelled(true));

        Entity refused =
                world().spawn(
                                where(),
                                ArmorStand.class,
                                e -> mountBothWays(e, wrap(horse), wrap(pig)));

        assertNothingAttached(refused, horse, pig);
    }

    @Test
    void theEntityGoesToTheWorldThatWasAsked() {
        Location elsewhere = new Location(Bukkit.getWorlds().get(1), 3, 70, 4);

        Entity entity = world().spawn(elsewhere, ArmorStand.class);

        assertThat(entity.getWorld()).isEqualTo(world());
    }

    @Test
    void aFunctionThatThrowsKeepsTheEntityOutAndTheCallerSeesIt() {
        List<Entity> given = new ArrayList<>();

        assertThatThrownBy(() ->
                        world().spawn(
                                        where(),
                                        ArmorStand.class,
                                        e -> {
                                            given.add(e);
                                            throw new IllegalStateException("boom");
                                        }))
                .hasMessage("boom");

        assertThat(seen).isEmpty();
        assertThat(given.get(0).isValid()).isFalse();
    }

    @Test
    void anEntityTheFunctionRemovesIsNotAdded() {
        Entity entity = world().spawn(where(), ArmorStand.class, Entity::remove);

        assertThat(entity.isValid()).isFalse();
        assertThat(seen).isEmpty();
    }

    @Test
    void withNoSpawnListenerTheFunctionStillRuns() {
        HandlerList.unregisterAll(listener);

        Entity entity = world().spawn(where(), ArmorStand.class, e -> e.setCustomName("Quiet"));

        assertThat(entity.getCustomName()).isEqualTo("Quiet");
        assertThatThrownBy(() ->
                        world().spawn(
                                        where(),
                                        ArmorStand.class,
                                        e -> {
                                            throw new IllegalStateException("late");
                                        }))
                .hasMessage("late");
    }

    @Test
    void whatErisCannotWrapIsRefusedBeforeAnythingSpawns() {
        int before = spawned();

        for (Class<? extends Entity> type : List.of(Zombie.class, ItemFrame.class, Item.class)) {
            assertThatThrownBy(() -> world().spawn(where(), type))
                    .isInstanceOf(UnsupportedOperationException.class);
        }
        assertThatThrownBy(() -> world().spawn(where(), Mob.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> world().spawn(null, ArmorStand.class))
                .hasMessage("Location cannot be null");

        assertThat(spawned()).isEqualTo(before);
    }

    /** The class a spawn by class is judged by is the class the wrapper really gets. */
    @Test
    void theAnnouncedWrapperClassIsTheOneCreated() {
        ErisObjects objects = ((ErisServer) Bukkit.getServer()).objects();
        for (EntityType type : EntityType.values()) {
            Class<? extends Entity> api = type.getEntityClass();
            if (api == null
                    || type == EntityType.PLAYER
                    || type == EntityType.ITEM
                    || org.bukkit.entity.Hanging.class.isAssignableFrom(api)) {
                continue;
            }
            boolean living = org.bukkit.entity.LivingEntity.class.isAssignableFrom(api);
            String key = type.getKey().toString();
            LocationRecord at = new LocationRecord("minecraft:overworld", 0, 64, 0, 0, 0);
            FakeWorlds.FakeEntity entity =
                    living
                            ? new FakeWorlds.FakeLiving(bridge, key, at)
                            : new FakeWorlds.FakeEntity(bridge, key, at);
            // The platform gives every bobber its own bridge (ADR-043 section 7).
            if (type == EntityType.FISHING_BOBBER) {
                entity = new FakeWorlds.FakeBobber(bridge, at);
            }

            assertThat(objects.entity(entity).getClass())
                    .as(key)
                    .isEqualTo(objects.wrapperClass(key, ErisObjects.fromApi(api, living), living));
        }
    }
}
