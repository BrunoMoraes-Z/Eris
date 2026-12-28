// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.EntityDeath;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.EntityTeleport;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerChangedWorld;
import dev.brms.eris.bridge.PlayerRespawn;
import dev.brms.eris.bridge.RespawnCause;
import dev.brms.eris.bridge.TeleportReason;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * M2 binding behaviour against a fake bridge: the world directory, the world, chunk, entity and
 * player members, the teleport rules and events (checked against Paper 1.21.1 build 133 with {@code
 * javap}), the thread rules of ADR-009, and the hooks from the game.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings("deprecation") // the legacy string API is what plugins call
class WorldEntityTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private Plugin plugin;
    private final List<Event> seen = new ArrayList<>();
    private final Listener listener = new Listener() {};

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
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
        for (Class<? extends Event> type :
                List.of(
                        PlayerTeleportEvent.class,
                        EntityTeleportEvent.class,
                        CreatureSpawnEvent.class,
                        EntityDeathEvent.class,
                        PlayerDeathEvent.class,
                        PlayerChangedWorldEvent.class,
                        PlayerRespawnEvent.class,
                        org.bukkit.event.world.WorldInitEvent.class,
                        WorldLoadEvent.class)) {
            Bukkit.getPluginManager()
                    .registerEvent(
                            type,
                            listener,
                            EventPriority.NORMAL,
                            (l, event) -> seen.add(event),
                            plugin);
        }
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private <T> T last(Class<T> type) {
        for (int i = seen.size() - 1; i >= 0; i--) {
            if (type.isInstance(seen.get(i))) {
                return type.cast(seen.get(i));
            }
        }
        throw new AssertionError("no " + type.getSimpleName() + " in " + seen);
    }

    /** Runs {@code action} on a thread that is not the fake's main thread. */
    private <T> T offThread(java.util.concurrent.Callable<T> action) throws Exception {
        AtomicReference<Object> result = new AtomicReference<>();
        Thread thread =
                new Thread(() -> {
                    try {
                        result.set(action.call());
                    } catch (Throwable t) {
                        result.set(t);
                    }
                });
        thread.start();
        thread.join();
        if (result.get() instanceof Exception e) {
            throw e;
        }
        if (result.get() instanceof Error e) {
            throw e;
        }
        @SuppressWarnings("unchecked")
        T value = (T) result.get();
        return value;
    }

    // --- Worlds -----------------------------------------------------------------------------

    @Test
    void theWorldDirectoryIsServedThroughTheServer() {
        List<World> worlds = Bukkit.getWorlds();

        assertThat(worlds)
                .extracting(World::getName)
                .containsExactly("world", "world_nether", "twilightforest_twilight_forest");
        assertThat(Bukkit.getWorld("WORLD")).isSameAs(worlds.get(0));
        assertThat(Bukkit.getWorld(worlds.get(1).getUID())).isSameAs(worlds.get(1));
        assertThat(Bukkit.getWorld(worlds.get(2).getKey())).isSameAs(worlds.get(2));
        assertThat(worlds.get(0).getKey().toString()).isEqualTo("minecraft:overworld");
        assertThat(worlds.get(0).getEnvironment()).isEqualTo(World.Environment.NORMAL);
        assertThat(worlds.get(1).getEnvironment()).isEqualTo(World.Environment.NETHER);
        assertThat(worlds.get(2).getEnvironment()).isEqualTo(World.Environment.CUSTOM);
        assertThat(Bukkit.getWorld("missing")).isNull();
        assertThat(worlds.get(0).toString()).isEqualTo("CraftWorld{name=world}");
    }

    @Test
    void aWorldReportsItsStateAndEqualsByUid() {
        World world = Bukkit.getWorld("world");

        assertThat(world.getSeed()).isEqualTo(4242L);
        assertThat(world.getMinHeight()).isEqualTo(-64);
        assertThat(world.getMaxHeight()).isEqualTo(320);
        assertThat(world.getTime()).isEqualTo(1000);
        // Paper: getFullTime is the unbounded day time, getTime its remainder, getGameTime the age.
        assertThat(world.getFullTime()).isEqualTo(5 * 24000 + 1000);
        world.setFullTime(7 * 24000 + 250);
        assertThat(world.getFullTime()).isEqualTo(7 * 24000 + 250);
        assertThat(world.getTime()).isEqualTo(250);
        world.setTime(1000);
        assertThat(world.getFullTime()).isEqualTo(7 * 24000 + 1000);
        world.setFullTime(5 * 24000 + 1000);
        assertThat(world.getGameTime()).isEqualTo(123456);
        Location spawn = world.getSpawnLocation();
        assertThat(spawn.getWorld()).isSameAs(world);
        assertThat(spawn.getX()).isEqualTo(0.5);
        assertThat(spawn.getYaw()).isEqualTo(90f);
        assertThat(world.getGameRuleValue("doDaylightCycle")).isEqualTo("true");
        assertThat(world.getGameRuleValue("noSuchRule")).isNull();
        assertThat(world.equals(Bukkit.getWorld("world"))).isTrue();
        assertThat(world.equals(Bukkit.getWorld("world_nether"))).isFalse();
    }

    @Test
    void generationStorageAndRuleListingsAreAnsweredFromTheWorld(@TempDir Path container)
            throws IOException {
        World world = Bukkit.getWorld("world");
        World nether = Bukkit.getWorld("world_nether");
        World modded = Bukkit.getWorlds().get(2);
        assertThat(world.getGenerator()).isNull();
        assertThat(world.getBiomeProvider()).isNull();

        // The bridge's folder is the answer: a stale copy in the world container never wins, and
        // a nested level-name is found (ADR-055).
        Path before = bridge.serverInfo.worldContainer;
        bridge.serverInfo.worldContainer = container;
        try {
            Path stale = Files.createDirectories(container.resolve("main"));
            Files.writeString(stale.resolve("uid.dat"), "stale");
            Path live = container.resolve("worlds").resolve("main");
            bridge.worlds.world("minecraft:overworld").folder = live;
            bridge.worlds.world("minecraft:the_nether").folder = live.resolve("DIM-1");
            assertThat(world.getWorldFolder()).isEqualTo(live.toFile());
            assertThat(nether.getWorldFolder()).isEqualTo(live.resolve("DIM-1").toFile());
            assertThat(modded.getWorldFolder())
                    .isEqualTo(bridge.worlds.world(modded.getKey().toString()).folder.toFile());
        } finally {
            bridge.serverInfo.worldContainer = before;
        }

        FakeWorlds.FakeWorld fake = bridge.worlds.world("minecraft:overworld");
        assertThat(world.getGameRules()).contains("doDaylightCycle").isSorted();
        assertThat(world.getGameRules()).allMatch(world::isGameRule);
        assertThatThrownBy(() -> world.isGameRule("")).isInstanceOf(IllegalArgumentException.class);
        String old = fake.rules.put("spawnChunkRadius", "2");
        bridge.worlds.world("minecraft:the_nether").rules.put("spawnChunkRadius", "2");
        assertThat(world.getKeepSpawnInMemory()).isTrue();
        assertThat(nether.getKeepSpawnInMemory()).isFalse();
        fake.rules.put("spawnChunkRadius", "0");
        assertThat(world.getKeepSpawnInMemory()).isFalse();
        if (old == null) {
            fake.rules.remove("spawnChunkRadius");
        } else {
            fake.rules.put("spawnChunkRadius", old);
        }
    }

    @Test
    @SuppressWarnings("removal") // legacy ids are what plugins call
    void effectTypesAnswerPapersIdsAndCategories() {
        var speed = org.bukkit.potion.PotionEffectType.SPEED;
        assertThat(speed.getId()).isEqualTo(1);
        assertThat(org.bukkit.potion.PotionEffectType.INFESTED.getId()).isEqualTo(39);
        assertThat(org.bukkit.potion.PotionEffectType.getById(8))
                .isEqualTo(org.bukkit.potion.PotionEffectType.JUMP_BOOST);
        assertThat(org.bukkit.potion.PotionEffectType.getById(400)).isNull();
        assertThat(speed.getCategory())
                .isEqualTo(org.bukkit.potion.PotionEffectTypeCategory.BENEFICIAL);
        assertThat(org.bukkit.potion.PotionEffectType.POISON.getCategory())
                .isEqualTo(org.bukkit.potion.PotionEffectTypeCategory.HARMFUL);
        assertThat(org.bukkit.potion.PotionEffectType.GLOWING.getCategory())
                .isEqualTo(org.bukkit.potion.PotionEffectTypeCategory.NEUTRAL);

        var modded =
                new ErisPotionEffectType(
                        "mod:b", () -> List.of("mod:b", "minecraft:speed", "mod:a"));
        assertThat(modded.getId()).isEqualTo(41);
        assertThat(modded.getCategory())
                .isEqualTo(org.bukkit.potion.PotionEffectTypeCategory.NEUTRAL);
    }

    @Test
    void worldSettersRunOnTheServerThreadAndQueueOtherwise() throws Exception {
        World world = Bukkit.getWorld("world");
        FakeWorlds.FakeWorld fake = bridge.worlds.world("minecraft:overworld");

        world.setTime(6000);
        world.setStorm(true);
        assertThat(fake.dayTime()).isEqualTo(6000);
        assertThat(fake.raining).isTrue();

        // Paper does not guard setTime: off-thread it is applied once, on the next tick.
        offThread(() -> {
            world.setTime(18000);
            return null;
        });
        assertThat(fake.dayTime()).isEqualTo(6000);
        bridge.tick(1);
        assertThat(fake.dayTime()).isEqualTo(18000);

        // setSpawnLocation returns a value: it is guarded, with Paper's exception type.
        assertThatThrownBy(() -> offThread(() -> world.setSpawnLocation(1, 2, 3)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Asynchronous world spawn!");
        assertThat(world.setSpawnLocation(10, 70, -4)).isTrue();
        assertThat(fake.spawn.x()).isEqualTo(10);
    }

    // --- Chunks -----------------------------------------------------------------------------

    @Test
    void chunksLoadSynchronouslyOnTheServerThreadAndAsynchronouslyFromAnywhere() throws Exception {
        World world = Bukkit.getWorld("world");

        Chunk chunk = world.getChunkAt(3, -2);
        assertThat(chunk.getX()).isEqualTo(3);
        assertThat(chunk.getZ()).isEqualTo(-2);
        assertThat(chunk.getWorld()).isSameAs(world);
        assertThat(chunk.isLoaded()).isTrue();
        assertThat(world.isChunkLoaded(3, -2)).isTrue();
        assertThat(world.getLoadedChunks()).contains(chunk);
        assertThat(world.getChunkAt(new Location(world, 50, 64, -30)))
                .isEqualTo(world.getChunkAt(3, -2));
        // generate=false on a chunk that does not exist: null, and nothing is created.
        assertThat(world.getChunkAt(900, 900, false)).isNull();
        assertThat(world.isChunkLoaded(900, 900)).isFalse();

        // Paper: loadChunk is guarded, getChunkAt is not (it waits for the server thread).
        assertThatThrownBy(() -> offThread(() -> world.loadChunk(1, 1, true)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Asynchronous chunk load!");
        CompletableFuture<Chunk> waiting =
                CompletableFuture.supplyAsync(() -> world.getChunkAt(1, 1));
        for (int i = 0; i < 200 && !waiting.isDone(); i++) {
            Thread.sleep(5);
            bridge.tick(1);
        }
        assertThat(waiting.get().getX()).isEqualTo(1);

        // The async variants never block and complete on the next tick.
        CompletableFuture<Chunk> future = world.getChunkAtAsync(7, 7);
        assertThat(future).isNotDone();
        bridge.tick(1);
        assertThat(future).isCompleted();
        assertThat(future.get().getX()).isEqualTo(7);
        CompletableFuture<Chunk> missing = world.getChunkAtAsync(901, 901, false);
        bridge.tick(1);
        assertThat(missing.get()).isNull();
        CompletableFuture<Chunk> fromThread = offThread(() -> world.getChunkAtAsync(8, 8));
        bridge.tick(1);
        assertThat(fromThread.get().getZ()).isEqualTo(8);
    }

    @Test
    void anOffThreadChunkLoadThatEndsEmptyThrowsAsOnPaper() throws Exception {
        World world = Bukkit.getWorld("world");
        FakeWorlds.FakeWorld fake = bridge.worlds.world("minecraft:overworld");
        fake.abandonLoads = true;
        try {
            assertThatThrownBy(() -> offThread(() -> world.getChunkAt(1, 1)))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Chunk not loaded when requested");
            assertThat(offThread(() -> world.getChunkAt(1, 1, false))).isNull();
        } finally {
            fake.abandonLoads = false;
        }
    }

    // --- Entities and players ---------------------------------------------------------------

    @Test
    void aPlayerIsAnEntityInAWorld() {
        FakeBridge.FakePlayer fake = bridge.connect("Alice");
        Player player = Bukkit.getPlayer(fake.uuid());

        assertThat(player.getWorld()).isSameAs(Bukkit.getWorld("world"));
        assertThat(player.getLocation().getWorld()).isSameAs(player.getWorld());
        assertThat(player.getLocation().getY()).isEqualTo(64);
        assertThat(player.getType()).isEqualTo(EntityType.PLAYER);
        assertThat(player.getEntityId()).isEqualTo(fake.entityId());
        assertThat(player.isValid()).isTrue();
        assertThat(player.getHealth()).isEqualTo(20);
        assertThat(Bukkit.getWorld("world").getPlayers()).contains(player);
        assertThat(Bukkit.getWorld("world").getEntities()).contains(player);
        assertThat(Bukkit.getWorld("world").getEntity(fake.uuid())).isSameAs(player);
        // One wrapper per player: the player is the same object everywhere.
        assertThat(player.getPlayer()).isSameAs(player);
    }

    @Test
    void noEntityTypeIsBothAnimalsAndMonster() {
        // The factory picks one wrapper per API class by testing Animals before Monster; the two
        // must be disjoint for that order not to matter.
        for (EntityType type : EntityType.values()) {
            Class<?> api = type.getEntityClass();
            if (api == null) {
                continue;
            }
            assertThat(
                            org.bukkit.entity.Animals.class.isAssignableFrom(api)
                                    && org.bukkit.entity.Monster.class.isAssignableFrom(api))
                    .as(type.name())
                    .isFalse();
        }
    }

    @Test
    void theAgeableNonAnimalsAreAgeableWithoutTheFacade() {
        var at = new LocationRecord("minecraft:overworld", 6, 70, 6, 0, 0);
        World world = Bukkit.getWorld("world");
        for (String key :
                new String[] {
                    "villager",
                    "wandering_trader",
                    "zombie",
                    "husk",
                    "drowned",
                    "zombie_villager",
                    "zombified_piglin",
                    "piglin",
                    "piglin_brute",
                    "zoglin"
                }) {
            var fake = new FakeWorlds.FakeLiving(bridge, "minecraft:" + key, at);
            assertThat(world.getEntity(fake.uuid()))
                    .as(key)
                    .isInstanceOf(org.bukkit.entity.Creature.class)
                    .isInstanceOf(org.bukkit.entity.Ageable.class);
        }
        var cow = new FakeWorlds.FakeLiving(bridge, "minecraft:cow", at);
        assertThat(world.getEntity(cow.uuid())).isInstanceOf(org.bukkit.entity.Ageable.class);
    }

    @Test
    void entitiesImplementTheSubInterfacesOfTheirApiClass() {
        var at = new LocationRecord("minecraft:overworld", 6, 70, 6, 0, 0);
        World world = Bukkit.getWorld("world");
        java.util.function.Function<String, Entity> spawned =
                key -> world.getEntity(new FakeWorlds.FakeLiving(bridge, key, at).uuid());

        // GriefPrevention protects livestock by instanceof Animals.
        assertThat(spawned.apply("minecraft:cow"))
                .isInstanceOf(org.bukkit.entity.Animals.class)
                .isInstanceOf(org.bukkit.entity.Creature.class)
                .isInstanceOf(org.bukkit.entity.Mob.class)
                .isNotInstanceOf(org.bukkit.entity.Monster.class)
                .isNotInstanceOf(org.bukkit.entity.Tameable.class);
        // A wolf and a horse are tameable animals (ADR-025).
        assertThat(spawned.apply("minecraft:wolf"))
                .isInstanceOf(org.bukkit.entity.Tameable.class)
                .isInstanceOf(org.bukkit.entity.Animals.class);
        assertThat(spawned.apply("minecraft:horse"))
                .isInstanceOf(org.bukkit.entity.Tameable.class)
                .isInstanceOf(org.bukkit.entity.Animals.class);
        // A mob reports no target and no leash, without throwing (GriefPrevention asks).
        var cowMob = (org.bukkit.entity.Mob) spawned.apply("minecraft:cow");
        assertThat(cowMob.getTarget()).isNull();
        assertThat(cowMob.isLeashed()).isFalse();
        assertThat(spawned.apply("minecraft:zombie"))
                .isInstanceOf(org.bukkit.entity.Monster.class)
                .isInstanceOf(org.bukkit.entity.Creature.class)
                .isNotInstanceOf(org.bukkit.entity.Animals.class);
        assertThat(spawned.apply("minecraft:villager"))
                .isInstanceOf(org.bukkit.entity.Creature.class)
                .isNotInstanceOf(org.bukkit.entity.Animals.class)
                .isNotInstanceOf(org.bukkit.entity.Monster.class);
        assertThat(spawned.apply("minecraft:slime"))
                .isInstanceOf(org.bukkit.entity.Mob.class)
                .isNotInstanceOf(org.bukkit.entity.Creature.class);
        assertThat(spawned.apply("minecraft:armor_stand"))
                .isInstanceOf(LivingEntity.class)
                .isNotInstanceOf(org.bukkit.entity.Mob.class);
        // A mod's living entity the bridge cannot categorise stays a plain living entity.
        Entity modded = spawned.apply("create:blaze_cake_thrower");
        assertThat(modded)
                .isInstanceOf(LivingEntity.class)
                .isNotInstanceOf(org.bukkit.entity.Mob.class);
        // Entities keep their health and type through the sub-class.
        Entity cow = spawned.apply("minecraft:cow");
        assertThat(cow.getType()).isEqualTo(EntityType.COW);
        assertThat(((LivingEntity) cow).getHealth()).isEqualTo(20);
        // A projectile is a Projectile, not a living entity (ADR-025).
        var arrow = new FakeWorlds.FakeEntity(bridge, "minecraft:arrow", at);
        assertThat(world.getEntity(arrow.uuid()))
                .isInstanceOf(org.bukkit.entity.Projectile.class)
                .isNotInstanceOf(LivingEntity.class);
    }

    @Test
    void entityWrappersAreUniquePerEntityAndKnowTheirType() {
        var at = new LocationRecord("minecraft:overworld", 5, 70, 5, 0, 0);
        var zombie = new FakeWorlds.FakeLiving(bridge, "minecraft:zombie", at);
        var modded = new FakeWorlds.FakeEntity(bridge, "create:contraption", at);
        World world = Bukkit.getWorld("world");

        Entity wrapper = world.getEntity(zombie.uuid());
        assertThat(wrapper).isInstanceOf(LivingEntity.class);
        assertThat(world.getEntity(zombie.uuid())).isSameAs(wrapper);
        assertThat(wrapper.getType()).isEqualTo(EntityType.ZOMBIE);
        assertThat(wrapper.getName()).isEqualTo("Zombie");
        assertThat(((LivingEntity) wrapper).getHealth()).isEqualTo(20);
        assertThat(world.getLivingEntities()).contains((LivingEntity) wrapper);
        // A type without a Bukkit constant is UNKNOWN, as in Paper.
        Entity unknown = world.getEntity(modded.uuid());
        assertThat(unknown).isNotInstanceOf(LivingEntity.class);
        assertThat(unknown.getType()).isEqualTo(EntityType.UNKNOWN);
        assertThat(world.getEntitiesByClass(LivingEntity.class)).contains((LivingEntity) wrapper);

        wrapper.setCustomName("§aBob");
        assertThat(zombie.customName).isEqualTo("§aBob");
        assertThat(wrapper.getCustomName()).isEqualTo("§aBob");
        assertThat(wrapper.getName()).isEqualTo("§aBob");
    }

    @Test
    void playerTeleportFiresPlayerTeleportEventAndMovesAcrossWorlds() {
        FakeBridge.FakePlayer fake = bridge.connect("Bob");
        Player player = Bukkit.getPlayer(fake.uuid());
        World nether = Bukkit.getWorld("world_nether");
        seen.clear();

        boolean moved = player.teleport(new Location(nether, 10, 80, 20, 45f, 10f));

        assertThat(moved).isTrue();
        PlayerTeleportEvent event = last(PlayerTeleportEvent.class);
        assertThat(event.getPlayer()).isSameAs(player);
        assertThat(event.getCause()).isEqualTo(PlayerTeleportEvent.TeleportCause.PLUGIN);
        assertThat(event.getFrom().getWorld().getName()).isEqualTo("world");
        assertThat(event.getTo().getWorld()).isSameAs(nether);
        assertThat(fake.teleports).hasSize(1);
        assertThat(fake.teleports.get(0).to())
                .isEqualTo(new LocationRecord("minecraft:the_nether", 10, 80, 20, 45f, 10f));
        assertThat(fake.teleports.get(0).reason()).isEqualTo(TeleportReason.PLUGIN);
        assertThat(player.getWorld()).isSameAs(nether);
        assertThat(nether.getPlayers()).contains(player);
        assertThat(Bukkit.getWorld("world").getPlayers()).doesNotContain(player);
    }

    @Test
    void aCancelledOrRedirectedTeleportBehavesLikePaper() {
        FakeBridge.FakePlayer fake = bridge.connect("Carol");
        Player player = Bukkit.getPlayer(fake.uuid());
        World world = Bukkit.getWorld("world");
        Listener cancel = new Listener() {};
        Bukkit.getPluginManager()
                .registerEvent(
                        PlayerTeleportEvent.class,
                        cancel,
                        EventPriority.HIGH,
                        (l, e) -> {
                            PlayerTeleportEvent event = (PlayerTeleportEvent) e;
                            if (event.getTo().getX() == 111) {
                                event.setCancelled(true);
                            } else if (event.getTo().getX() == 222) {
                                event.setTo(new Location(world, 333, 90, 0));
                            }
                        },
                        plugin);

        assertThat(player.teleport(new Location(world, 111, 64, 0))).isFalse();
        assertThat(fake.teleports).isEmpty();
        assertThat(player.teleport(new Location(world, 222, 64, 0))).isTrue();
        assertThat(fake.teleports.get(0).to().x()).isEqualTo(333);
        // A dead player and a null location are refused before any event.
        fake.health = 0;
        seen.clear();
        assertThat(player.teleport(new Location(world, 1, 64, 0))).isFalse();
        assertThat(seen).isEmpty();
        assertThatThrownBy(() -> player.teleport((Location) null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("location cannot be null");
        fake.health = 20;
    }

    @Test
    void anEntityTeleportFiresEntityTeleportEventAndRespectsPassengers() {
        var at = new LocationRecord("minecraft:overworld", 0, 64, 0, 0, 0);
        var cow = new FakeWorlds.FakeLiving(bridge, "minecraft:cow", at);
        var rider = new FakeWorlds.FakeLiving(bridge, "minecraft:zombie", at);
        World world = Bukkit.getWorld("world");
        Entity cowWrapper = world.getEntity(cow.uuid());
        seen.clear();

        assertThat(cowWrapper.teleport(new Location(world, 4, 65, 4))).isTrue();
        EntityTeleportEvent event = last(EntityTeleportEvent.class);
        assertThat(event.getEntity()).isSameAs(cowWrapper);
        assertThat(cow.location().x()).isEqualTo(4);

        // A vehicle without RETAIN_PASSENGERS cannot be teleported (CraftEntity#teleport).
        cow.passengers.add(rider);
        rider.vehicle = cow;
        seen.clear();
        assertThat(cowWrapper.teleport(new Location(world, 8, 65, 8))).isFalse();
        assertThat(seen).isEmpty();
        assertThat(cowWrapper.getPassengers()).hasSize(1);
        assertThat(world.getEntity(rider.uuid()).getVehicle()).isSameAs(cowWrapper);
        assertThat(world.getEntity(rider.uuid()).isInsideVehicle()).isTrue();
    }

    @Test
    void teleportOffTheServerThreadThrowsAndAsyncTeleportFiresEventsAfterTheChunkLoads()
            throws Exception {
        FakeBridge.FakePlayer fake = bridge.connect("Dave");
        Player player = Bukkit.getPlayer(fake.uuid());
        World world = Bukkit.getWorld("world");
        Location target = new Location(world, 1600, 64, 1600);

        assertThatThrownBy(() -> offThread(() -> player.teleport(target)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Asynchronous entity teleport!");

        seen.clear();
        CompletableFuture<Boolean> done = offThread(() -> player.teleportAsync(target));
        // Nothing moved and no event fired until the chunk is there.
        assertThat(done).isNotDone();
        assertThat(seen).isEmpty();
        bridge.tick(1);
        assertThat(done.get()).isTrue();
        assertThat(last(PlayerTeleportEvent.class).getTo().getX()).isEqualTo(1600);
        assertThat(fake.teleports.get(fake.teleports.size() - 1).to().x()).isEqualTo(1600);
        assertThat(world.isChunkLoaded(100, 100)).isTrue();
    }

    @Test
    void playerStateIsServedAndSettersQueueOffThread() throws Exception {
        FakeBridge.FakePlayer fake = bridge.connect("Erin");
        Player player = Bukkit.getPlayer(fake.uuid());

        assertThat(player.getGameMode()).isEqualTo(GameMode.SURVIVAL);
        player.setGameMode(GameMode.CREATIVE);
        assertThat(fake.gameMode.name()).isEqualTo("CREATIVE");
        player.setFoodLevel(7);
        assertThat(player.getFoodLevel()).isEqualTo(7);
        assertThat(player.getAllowFlight()).isFalse();
        assertThatThrownBy(() -> player.setFlying(true))
                .isInstanceOf(IllegalArgumentException.class);
        player.setAllowFlight(true);
        player.setFlying(true);
        assertThat(player.isFlying()).isTrue();
        assertThatThrownBy(() -> player.setHealth(99)).isInstanceOf(IllegalArgumentException.class);
        player.setHealth(5);
        assertThat(fake.health).isEqualTo(5);
        offThread(() -> {
            player.setHealth(9);
            return null;
        });
        assertThat(fake.health).isEqualTo(5);
        bridge.tick(1);
        assertThat(fake.health).isEqualTo(9);

        assertThat(player.getDisplayName()).isEqualTo("Erin");
        player.setDisplayName("§cE");
        // Paper appends the last colours of the text that was set (DisplayNames#getLegacy).
        assertThat(player.getDisplayName()).isEqualTo("§cE§c");
        assertThat(player.getRespawnLocation()).isNull();
        fake.bed = new LocationRecord("minecraft:overworld", 9, 64, 9, 0, 0);
        assertThat(player.getRespawnLocation().getX()).isEqualTo(9);

        assertThatThrownBy(() ->
                        offThread(() -> {
                            player.kickPlayer("x");
                            return null;
                        }))
                .hasMessage("Asynchronous player kick!");
        player.kickPlayer("bye");
        assertThat(fake.kicked).isEqualTo("bye");
    }

    // --- Hooks from the game ----------------------------------------------------------------

    @Test
    void gameHooksReachTheBukkitEventsAndWriteTheAnswerBack() {
        FakeBridge.FakePlayer fake = bridge.connect("Frank");
        Player player = Bukkit.getPlayer(fake.uuid());
        var at = new LocationRecord("minecraft:overworld", 2, 64, 2, 0, 0);
        var zombie = new FakeWorlds.FakeLiving(bridge, "minecraft:zombie", at);

        // Spawn: a living entity is a CreatureSpawnEvent; cancelling is honoured; disk loads skip.
        Listener veto = new Listener() {};
        Bukkit.getPluginManager()
                .registerEvent(
                        CreatureSpawnEvent.class,
                        veto,
                        EventPriority.HIGH,
                        (l, e) -> ((CreatureSpawnEvent) e).setCancelled(true),
                        plugin);
        seen.clear();
        EntitySpawn fresh = new EntitySpawn(zombie, false);
        bridge.entitySpawn.fire(fresh);
        assertThat(fresh.cancelled()).isTrue();
        assertThat(last(CreatureSpawnEvent.class).getEntityType()).isEqualTo(EntityType.ZOMBIE);
        seen.clear();
        EntitySpawn fromDisk = new EntitySpawn(zombie, true);
        bridge.entitySpawn.fire(fromDisk);
        assertThat(fromDisk.cancelled()).isFalse();
        assertThat(seen).isEmpty();

        // Death: a player gets PlayerDeathEvent only, anything else EntityDeathEvent.
        seen.clear();
        bridge.entityDeath.fire(new EntityDeath(fake, "minecraft:fall", Optional.of(zombie)));
        PlayerDeathEvent death = last(PlayerDeathEvent.class);
        assertThat(death.getEntity()).isSameAs(player);
        assertThat(death.getDamageSource().getDamageType().getKey().toString())
                .isEqualTo("minecraft:fall");
        assertThat(death.getDamageSource().getCausingEntity().getUniqueId())
                .isEqualTo(zombie.uuid());
        assertThat(seen.stream().filter(e -> e.getClass() == EntityDeathEvent.class)).isEmpty();
        bridge.entityDeath.fire(new EntityDeath(zombie, "minecraft:generic", Optional.empty()));
        assertThat(last(EntityDeathEvent.class).getEntityType()).isEqualTo(EntityType.ZOMBIE);

        // Game-originated teleport: a plugin can redirect or cancel it.
        Listener redirect = new Listener() {};
        Bukkit.getPluginManager()
                .registerEvent(
                        PlayerTeleportEvent.class,
                        redirect,
                        EventPriority.HIGH,
                        (l, e) -> {
                            PlayerTeleportEvent event = (PlayerTeleportEvent) e;
                            if (event.getCause() == PlayerTeleportEvent.TeleportCause.ENDER_PEARL) {
                                event.setCancelled(true);
                            } else if (event.getCause()
                                    == PlayerTeleportEvent.TeleportCause.COMMAND) {
                                event.setTo(event.getTo().clone().add(100, 0, 0));
                            }
                        },
                        plugin);
        EntityTeleport command = new EntityTeleport(fake, at, at, TeleportReason.COMMAND);
        bridge.entityTeleport.fire(command);
        assertThat(command.cancelled()).isFalse();
        assertThat(command.to().x()).isEqualTo(102);
        EntityTeleport pearl = new EntityTeleport(fake, at, at, TeleportReason.ENDER_PEARL);
        bridge.entityTeleport.fire(pearl);
        assertThat(pearl.cancelled()).isTrue();

        // Respawn: the plugin moves the respawn location.
        Listener spawnPoint = new Listener() {};
        Bukkit.getPluginManager()
                .registerEvent(
                        PlayerRespawnEvent.class,
                        spawnPoint,
                        EventPriority.HIGH,
                        (l, e) ->
                                ((PlayerRespawnEvent) e)
                                        .setRespawnLocation(
                                                new Location(
                                                        Bukkit.getWorld("world_nether"), 7, 70, 7)),
                        plugin);
        PlayerRespawn respawn = new PlayerRespawn(fake, at, RespawnCause.DEATH, false, false);
        bridge.respawn.fire(respawn);
        assertThat(respawn.location().worldKey()).isEqualTo("minecraft:the_nether");
        assertThat(respawn.location().x()).isEqualTo(7);

        // Changed world and world load.
        seen.clear();
        bridge.changedWorld.fire(new PlayerChangedWorld(fake, "minecraft:the_nether"));
        assertThat(last(PlayerChangedWorldEvent.class).getFrom().getName())
                .isEqualTo("world_nether");
        bridge.worldLoad.fire(
                new dev.brms.eris.bridge.WorldLoad(bridge.worlds.world("minecraft:overworld")));
        assertThat(last(WorldLoadEvent.class).getWorld()).isSameAs(Bukkit.getWorld("world"));
        // ADR-059: one init event per load, before it.
        assertThat(seen)
                .extracting(event -> event.getClass().getSimpleName())
                .containsSubsequence("WorldInitEvent", "WorldLoadEvent")
                .containsOnlyOnce("WorldInitEvent");
        assertThat(last(org.bukkit.event.world.WorldInitEvent.class).getWorld())
                .isSameAs(Bukkit.getWorld("world"));
    }

    @Test
    void getTagsListsEveryTagOfTheRegistryWithPapersRules() {
        for (String registry : List.of(org.bukkit.Tag.REGISTRY_BLOCKS, "items")) {
            assertThat(Bukkit.getTags(registry, org.bukkit.Material.class))
                    .extracting(tag -> tag.getKey().toString())
                    .containsExactly("minecraft:logs", "minecraft:planks", "minecraft:music_discs");
        }
        // The members are those of getTag: a modded one has no Material.
        assertThat(Bukkit.getTags("blocks", org.bukkit.Material.class))
                .filteredOn(tag -> tag.getKey().getKey().equals("planks"))
                .singleElement()
                .satisfies(tag ->
                        assertThat(tag.getValues())
                                .containsExactly(org.bukkit.Material.OAK_PLANKS));
        assertThatThrownBy(() -> Bukkit.getTags("blocks", org.bukkit.entity.EntityType.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(
                        "Block namespace (org.bukkit.entity.EntityType) must have material type");
        assertThatThrownBy(() -> Bukkit.getTags("nonsense", org.bukkit.Material.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Bukkit.getTags("fluids", org.bukkit.Fluid.class))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void aWorldReloadedUnderTheSameKeyGetsAFreshWrapper() {
        World before = Bukkit.getWorld("world_nether");
        bridge.worldUnload.fire(
                new dev.brms.eris.bridge.WorldUnload(bridge.worlds.world("minecraft:the_nether")));
        var fresh = bridge.worlds.reload("minecraft:the_nether");

        World after = Bukkit.getWorld("world_nether");

        assertThat(after).isNotSameAs(before);
        assertThat(Bukkit.getWorld("world_nether")).isSameAs(after);
        assertThat(after.getUID()).isEqualTo(fresh.uuid());
    }

    @Test
    void anAsyncTeleportRunsOnTheServerThreadEvenWhenTheChunkCompletesElsewhere() throws Exception {
        FakeBridge.FakePlayer fake = bridge.connect("Hank");
        Player player = Bukkit.getPlayer(fake.uuid());
        World world = Bukkit.getWorld("world");
        bridge.worlds.world("minecraft:overworld").completeOffThread = true;
        AtomicReference<Boolean> onMain = new AtomicReference<>();
        Listener probe = new Listener() {};
        Bukkit.getPluginManager()
                .registerEvent(
                        PlayerTeleportEvent.class,
                        probe,
                        EventPriority.LOWEST,
                        (l, e) -> onMain.set(Bukkit.isPrimaryThread()),
                        plugin);
        try {
            CompletableFuture<Boolean> done =
                    player.teleportAsync(new Location(world, 3200, 64, 3200));
            bridge.tick(1);
            for (int i = 0; i < 200 && fake.teleports.isEmpty(); i++) {
                Thread.sleep(5);
                bridge.tick(1);
            }
            assertThat(done.get(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThat(onMain.get()).isTrue();
        } finally {
            bridge.worlds.world("minecraft:overworld").completeOffThread = false;
        }
    }

    @Test
    void locationsOfUnloadedWorldsAreRefusedLikePaper() {
        FakeBridge.FakePlayer fake = bridge.connect("Gina");
        Player player = Bukkit.getPlayer(fake.uuid());

        assertThatThrownBy(() -> player.teleport(new Location(null, 1, 2, 3)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("location.world cannot be null");
        assertThat(UUID.randomUUID()).isNotNull();
    }
}
