// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.plugin.NmsAccess;
import dev.brms.eris.plugin.loader.FacadeLoader;
import dev.brms.eris.plugin.loader.NmsGrants;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** What the passenger writes and the mob loot getters ask of the CraftBukkit facade. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings("deprecation") // the legacy calls plugins make
class EntityCallsFacadeTest {

    private static final List<String> CALLS = new ArrayList<>();

    /** Entities the fake game has not, or not yet, added to a level. */
    private static final Set<UUID> OUTSIDE = new HashSet<>();

    /** Found through {@code ServiceLoader}. */
    public static final class RecordingFacade implements CraftFacade {
        @SuppressWarnings({"unchecked", "deprecation", "removal"})
        @Override
        public ErisServer newServer(GameBridge bridge, Object serverHandle) {
            return new ErisServer(bridge, this) {};
        }

        @Override
        public Player newPlayer(ErisServer server, PlayerBridge player) {
            return new ErisPlayer(server, player);
        }

        @Override
        public ErisWorld newWorld(ErisServer server, WorldBridge world) {
            return new ErisWorld(server, world);
        }

        @Override
        public ErisChunk newChunk(ErisServer server, ChunkBridge chunk) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Entity newEntity(ErisServer server, EntityBridge entity, EntityShape shape) {
            throw new UnsupportedOperationException();
        }

        @Override
        public LivingEntity newLivingEntity(
                ErisServer server, LivingEntityBridge entity, EntityShape shape) {
            return "minecraft:armor_stand".equals(entity.typeKey())
                    ? new ErisArmorStand(server, entity)
                    : new ErisMob(server, entity);
        }

        @Override
        public Class<?> wrapperClass(String typeKey, EntityShape shape, boolean living) {
            return ErisArmorStand.class;
        }

        @Override
        public boolean inLevel(EntityBridge entity) {
            return !OUTSIDE.contains(entity.uuid());
        }

        @Override
        public boolean startRiding(EntityBridge vehicle, EntityBridge passenger, boolean force) {
            CALLS.add("ride " + passenger.typeKey() + " on " + vehicle.typeKey() + " " + force);
            FakeWorlds.FakeEntity rider = (FakeWorlds.FakeEntity) passenger;
            stop(rider);
            rider.vehicle = (FakeWorlds.FakeEntity) vehicle;
            rider.vehicle.passengers.add(rider);
            return true;
        }

        @Override
        public void stopRiding(EntityBridge passenger) {
            CALLS.add("stop " + passenger.typeKey());
            stop((FakeWorlds.FakeEntity) passenger);
        }

        private static void stop(FakeWorlds.FakeEntity rider) {
            if (rider.vehicle != null) {
                rider.vehicle.passengers.remove(rider);
                rider.vehicle = null;
            }
        }

        @Override
        public BlockLoot mobLoot(LivingEntityBridge mob) {
            return new BlockLoot("minecraft:entities/slime", 7);
        }
    }

    private final FakeBridge bridge = new FakeBridge();
    private FacadeLoader facade;
    private PaperBinding binding;
    private Plugin plugin;
    private final Listener listener = new Listener() {};

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path services = Files.createDirectories(tmp.resolve("facade/META-INF/services"));
        Files.writeString(
                services.resolve(CraftFacade.class.getName()),
                RecordingFacade.class.getName() + "\n",
                StandardCharsets.UTF_8);
        ClassLoader layer = getClass().getClassLoader();
        Path plugins = Files.createDirectories(tmp.resolve("plugins"));
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        facade = new FacadeLoader(List.of(tmp.resolve("facade")), layer, layer);
        binding =
                new PaperBinding(
                        bridge,
                        layer,
                        plugins,
                        System.getLogger("eris-test"),
                        new NmsAccess(facade, new Object(), NmsGrants.parse(List.of())));
        binding.start();
        plugin = Bukkit.getPluginManager().getPlugin("Hello");
    }

    @AfterAll
    void stop() throws IOException {
        binding.close();
        facade.close();
    }

    @BeforeEach
    void clear() {
        CALLS.clear();
        OUTSIDE.clear();
        HandlerList.unregisterAll(listener);
    }

    private FakeWorlds.FakeLiving fake(String type) {
        return new FakeWorlds.FakeLiving(
                bridge, type, new LocationRecord("minecraft:overworld", 1, 65, 1, 0, 0));
    }

    private Entity wrap(FakeWorlds.FakeEntity entity) {
        return ((ErisServer) Bukkit.getServer()).objects().entity(entity);
    }

    @Test
    void setPassengerEjectsThenRidesWithoutForceAndAddPassengerForces() {
        FakeWorlds.FakeLiving vehicle = fake("minecraft:slime");
        FakeWorlds.FakeLiving old = fake("minecraft:zombie");
        vehicle.passengers.add(old);

        assertThat(wrap(vehicle).setPassenger(wrap(fake("minecraft:pig")))).isTrue();
        assertThat(vehicle.passengers).doesNotContain(old);
        assertThat(wrap(vehicle).addPassenger(wrap(fake("minecraft:cow")))).isTrue();
        assertThat(wrap(vehicle).removePassenger(wrap(old))).isTrue();

        assertThat(CALLS)
                .containsExactly(
                        "ride minecraft:pig on minecraft:slime false",
                        "ride minecraft:cow on minecraft:slime true",
                        "stop minecraft:zombie");
    }

    @Test
    void aMobAnswersItsLootTableAndSeed() {
        Mob slime = (Mob) wrap(fake("minecraft:slime"));

        assertThat(slime.getLootTable().getKey().toString()).isEqualTo("minecraft:entities/slime");
        assertThat(slime.getSeed()).isEqualTo(7);
        assertThat(slime.hasLootTable()).isTrue();
    }

    private void onSpawn(java.util.function.Consumer<CreatureSpawnEvent> action) {
        Bukkit.getPluginManager()
                .registerEvent(
                        CreatureSpawnEvent.class,
                        listener,
                        EventPriority.NORMAL,
                        (l, event) -> action.accept((CreatureSpawnEvent) event),
                        plugin);
    }

    private Location where() {
        return new Location(Bukkit.getWorlds().get(0), 1, 65, 1);
    }

    /** Mounts the entity on the way in, both ways, as a plugin may before it is added. */
    private void mountBothWays(Entity spawning, Entity vehicle, Entity rider) {
        OUTSIDE.add(spawning.getUniqueId());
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

        Entity refused = Bukkit.getWorlds().get(0).spawn(where(), ArmorStand.class);

        assertNothingAttached(refused, horse, pig);
    }

    @Test
    void aSpawnFunctionThatThrowsKeepsNoMount() {
        FakeWorlds.FakeLiving horse = fake("minecraft:horse");
        FakeWorlds.FakeLiving pig = fake("minecraft:pig");
        List<Entity> given = new ArrayList<>();
        onSpawn(event -> {});

        assertThatThrownBy(() ->
                        Bukkit.getWorlds()
                                .get(0)
                                .spawn(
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
    void aSpawnTheGameDoesNotTakeInKeepsNoMount() {
        FakeWorlds.FakeLiving horse = fake("minecraft:horse");
        FakeWorlds.FakeLiving pig = fake("minecraft:pig");
        onSpawn(event -> mountBothWays(event.getEntity(), wrap(horse), wrap(pig)));

        // Nobody cancels, and the entity never gets into the level: a later veto.
        Entity refused = Bukkit.getWorlds().get(0).spawn(where(), ArmorStand.class);

        assertNothingAttached(refused, horse, pig);
    }

    @Test
    void anAcceptedSpawnKeepsItsMounts() {
        FakeWorlds.FakeLiving horse = fake("minecraft:horse");
        FakeWorlds.FakeLiving zombie = fake("minecraft:zombie");
        onSpawn(event -> {
            OUTSIDE.add(zombie.uuid);
            assertThat(wrap(horse).addPassenger(event.getEntity())).isTrue();
        });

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
        onSpawn(event -> {
            OUTSIDE.add(spider.uuid);
            assertThat(wrap(horse).addPassenger(event.getEntity())).isTrue();
        });

        bridge.entitySpawn.fire(new EntitySpawn(spider, false, true));

        assertThat(horse.passengers).isEmpty();
        assertThat(spider.passengers).containsExactly(jockey);
    }
}
