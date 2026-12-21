// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityDeath;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.EntityTeleport;
import dev.brms.eris.bridge.GameModeKind;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.PlayerChangedWorld;
import dev.brms.eris.bridge.PlayerRespawn;
import dev.brms.eris.bridge.RespawnCause;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.TeleportReason;
import dev.brms.eris.bridge.TeleportRequest;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.bridge.WorldEnvironment;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import io.netty.channel.embedded.EmbeddedChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.visitors.CollectFields;
import net.minecraft.nbt.visitors.FieldSelector;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the M2 bridges (worlds, chunks, entities, players, teleport) and their hooks,
 * against the live game bridge that the plugin service created for the fixture plugins. The tests
 * live in the bridge package to reach the package-private platform classes.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WorldBridgeGameTests {

    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";

    private WorldBridgeGameTests() {}

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static WorldBridge overworld(GameTestHelper helper) {
        return bridge(helper).worlds().byKey(OVERWORLD).orElseThrow();
    }

    private static <T> T offThread(Supplier<T> action) {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread thread =
                new Thread(
                        () -> {
                            try {
                                result.set(action.get());
                            } catch (Throwable t) {
                                failure.set(t);
                            }
                        },
                        "eris-test-offthread");
        thread.start();
        try {
            thread.join(10_000);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        if (failure.get() != null) {
            throw new IllegalStateException("off-thread call failed", failure.get());
        }
        return result.get();
    }

    /**
     * A player in the player list with a name of its own: tests run side by side, and another test
     * looks players up by the default mock name.
     */
    private static ServerPlayer mockPlayer(GameTestHelper helper) {
        UUID id = UUID.randomUUID();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(
                        new GameProfile(id, "eris-m2-" + id.toString().substring(0, 8)), false);
        ServerPlayer player =
                new ServerPlayer(
                        helper.getLevel().getServer(),
                        helper.getLevel(),
                        cookie.gameProfile(),
                        cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    private static void removePlayer(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    @GameTest(template = "empty")
    public static void worldDirectoryListsNamesAndIdentity(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        MinecraftServer server = helper.getLevel().getServer();
        List<WorldBridge> worlds = bridge.worlds().list();
        require(helper, !worlds.isEmpty(), "no worlds");
        require(helper, worlds.get(0).key().equals(OVERWORLD), "the overworld is first");
        // Paper's order: overworld, nether, end, then mod dimensions in load order.
        List<String> keys = worlds.stream().map(WorldBridge::key).toList();
        require(
                helper,
                keys.indexOf(NETHER) < 0 || keys.indexOf(NETHER) == 1,
                "the nether is second: " + keys);
        require(
                helper,
                keys.indexOf("minecraft:the_end") < 0
                        || keys.indexOf("minecraft:the_end") == (keys.contains(NETHER) ? 2 : 1),
                "the end follows the nether: " + keys);
        require(helper, bridge.worlds().defaultWorld().key().equals(OVERWORLD), "default world");
        Path levelDir = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        String base = levelDir.getFileName().toString();
        WorldBridge overworld = overworld(helper);
        require(
                helper,
                overworld.name().equals(base),
                "overworld name is the level folder: " + overworld.name());
        require(
                helper,
                overworld.environment() == WorldEnvironment.NORMAL,
                "overworld environment");
        require(
                helper,
                bridge.worlds().byName(base.toUpperCase()).isPresent(),
                "name is case-insensitive");
        require(helper, bridge.worlds().byUuid(overworld.uuid()).isPresent(), "lookup by UUID");
        require(helper, Files.isRegularFile(levelDir.resolve("uid.dat")), "uid.dat exists");
        bridge.worlds()
                .byKey(NETHER)
                .ifPresent(nether -> {
                    require(
                            helper,
                            nether.name().equals(base + "_nether"),
                            "nether name " + nether.name());
                    require(
                            helper,
                            nether.environment() == WorldEnvironment.NETHER,
                            "nether environment");
                });
        for (WorldBridge world : worlds) {
            ServerLevel level = (ServerLevel) world.nativeHandle();
            require(helper, level != null && world.isLoaded(), world.key() + " has a live level");
            require(helper, world.seed() == level.getSeed(), "seed");
            require(helper, world.minHeight() == level.getMinBuildHeight(), "min height");
            require(helper, world.maxHeight() == level.getMaxBuildHeight(), "max height");
            require(
                    helper,
                    world.uuid().equals(bridge.worlds().byName(world.name()).orElseThrow().uuid()),
                    "name lookup");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void worldStateReadsAndWrites(GameTestHelper helper) {
        WorldBridge world = overworld(helper);
        ServerLevel level = helper.getLevel();
        long before = level.getDayTime();
        world.setDayTime(6000);
        require(helper, world.dayTime() == 6000, "day time " + world.dayTime());
        require(helper, level.getDayTime() % 24000 == 6000, "the game agrees");
        require(
                helper,
                world.dayTimeTotal() == level.getDayTime()
                        && world.dayTimeTotal() % 24000 == world.dayTime(),
                "dayTimeTotal is the unbounded game value");
        world.dayTimeTotal(before + 48000 + 5);
        require(
                helper,
                level.getDayTime() == before + 48005 && world.dayTime() == (before + 5) % 24000,
                "dayTimeTotal write keeps the day count the caller gave");
        world.setDayTime(world.dayTime());
        require(helper, world.dayTimeTotal() >= before + 48005, "setDayTime keeps the day count");
        level.setDayTime(before);
        world.setRaining(true);
        require(helper, world.isRaining() && level.getLevelData().isRaining(), "raining");
        world.setRaining(false);
        world.setThundering(true);
        require(helper, world.isThundering(), "thundering");
        world.setThundering(false);
        require(helper, world.gameRule("doDaylightCycle").isPresent(), "game rule by vanilla name");
        require(helper, world.gameRule("noSuchRule").isEmpty(), "unknown rule is empty");
        LocationRecord oldSpawn = world.spawn();
        require(
                helper,
                world.setSpawn(new LocationRecord(OVERWORLD, 10, 70, 10, 0, 0)),
                "set spawn");
        require(helper, world.spawn().x() == 10 && world.spawn().y() == 70, "spawn moved");
        world.setSpawn(oldSpawn);
        require(helper, world.fullTime() == level.getGameTime(), "world age");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 20000)
    public static void chunkLoadsSyncAndAsyncWithoutBlocking(GameTestHelper helper) {
        WorldBridge world = overworld(helper);
        ServerLevel level = helper.getLevel();
        Optional<ChunkBridge> sync = world.chunk(300, 300, true);
        require(helper, sync.isPresent() && sync.get().isLoaded(), "sync chunk is loaded");
        require(helper, level.getChunkSource().hasChunk(300, 300), "the game has it");
        require(helper, sync.get().nativeHandle() != null, "native handle");
        // generate=false on a chunk that was never generated must not create it.
        require(helper, world.chunk(-310, -310, false).isEmpty(), "sync generate=false is empty");
        require(helper, !level.getChunkSource().hasChunk(-310, -310), "and nothing was created");
        // Asynchronous: the call returns before the chunk is there, completion is on this thread.
        Thread caller = Thread.currentThread();
        AtomicReference<Thread> completedOn = new AtomicReference<>();
        CompletableFuture<Optional<ChunkBridge>> async = world.chunkAsync(400, 400, true, false);
        require(helper, !async.isDone(), "an ungenerated chunk is not ready at once");
        async.thenAccept(chunk -> completedOn.set(Thread.currentThread()));
        CompletableFuture<Optional<ChunkBridge>> missing =
                world.chunkAsync(-410, -410, false, false);
        helper.succeedWhen(() -> {
            awaitWallClock(async);
            awaitWallClock(missing);
            require(helper, async.isDone() && missing.isDone(), "futures complete");
            require(helper, async.join().isPresent(), "async chunk is present");
            require(helper, completedOn.get() == caller, "completed on the server thread");
            require(helper, missing.join().isEmpty(), "async generate=false is empty");
            require(helper, !level.getChunkSource().hasChunk(-410, -410), "no chunk was created");
        });
    }

    /**
     * generate=false end to end (the M2 blocker): a chunk generated, saved and unloaded again is
     * found on disk and loaded, and a never-generated one is not.
     */
    @GameTest(template = "empty", timeoutTicks = 20000)
    public static void generateFalseFindsChunksOnDisk(GameTestHelper helper) {
        WorldBridge world = overworld(helper);
        ServerLevel level = helper.getLevel();
        int x = 600;
        int z = 600;
        CompletableFuture<Optional<ChunkBridge>> generated = world.chunkAsync(x, z, true, false);
        AtomicInteger phase = new AtomicInteger();
        AtomicReference<CompletableFuture<Optional<ChunkBridge>>> second = new AtomicReference<>();
        helper.succeedWhen(() -> {
            if (phase.get() == 0) {
                awaitWallClock(generated);
                require(helper, generated.isDone(), "generating");
                require(helper, generated.join().isPresent(), "generated");
                level.getChunkSource().save(true);
                CollectFields fields =
                        new CollectFields(new FieldSelector(StringTag.TYPE, "Status"));
                level.getChunkSource()
                        .chunkMap
                        .chunkScanner()
                        .scanChunk(new ChunkPos(x, z), fields)
                        .join();
                require(helper, ChunkLoads.isFull(fields.getResult()), "saved as full");
                phase.set(1);
            }
            if (phase.get() == 1) {
                require(helper, !level.getChunkSource().hasChunk(x, z), "waiting for unload");
                second.set(world.chunkAsync(x, z, false, false));
                phase.set(2);
            }
            awaitWallClock(second.get());
            require(helper, second.get().isDone(), "second load pending");
            require(
                    helper,
                    second.get().join().isPresent(),
                    "generate=false loads a chunk that exists on disk");
            require(helper, level.getChunkSource().hasChunk(x, z), "and it is loaded");
        });
    }

    @GameTest(template = "empty")
    public static void entityReadsTeleportAndRemove(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        WorldBridge world = overworld(helper);
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos(2, 2, 2));
        Optional<EntityBridge> found = world.entity(pig.getUUID());
        require(helper, found.isPresent(), "lookup by UUID");
        EntityBridge entity = found.get();
        require(helper, entity instanceof LivingEntityBridge, "a pig is living");
        require(helper, entity.typeKey().equals("minecraft:pig"), "type key " + entity.typeKey());
        require(
                helper,
                entity.isAlive() && entity.worldKey().equals(OVERWORLD),
                "alive in the overworld");
        require(helper, entity.world().isPresent(), "world");
        require(
                helper,
                world.entities().stream().anyMatch(e -> e.uuid().equals(pig.getUUID())),
                "listed");
        LivingEntityBridge living = (LivingEntityBridge) entity;
        require(helper, living.maxHealth() == pig.getMaxHealth(), "max health");
        entity.setCustomName("\u00a7cBob");
        require(
                helper,
                entity.customName().orElse("").contains("Bob"),
                "custom name " + entity.customName());
        require(helper, pig.getCustomName().getString().equals("Bob"), "game name");
        entity.setVelocity(new Vec3d(0, 0.5, 0));
        require(helper, entity.velocity().y() == 0.5, "velocity");
        // A same-world teleport moves the entity and fires no hook.
        AtomicInteger hookCalls = new AtomicInteger();
        Subscription sub =
                bridge.entityHooks().teleport().subscribe(e -> hookCalls.incrementAndGet());
        LocationRecord target =
                new LocationRecord(OVERWORLD, pig.getX() + 5, pig.getY(), pig.getZ(), 90, 0);
        require(
                helper,
                entity.teleport(TeleportRequest.of(target, TeleportReason.PLUGIN)),
                "teleport");
        sub.close();
        require(helper, Math.abs(pig.getX() - target.x()) < 1e-6, "pig moved");
        require(helper, hookCalls.get() == 0, "no teleport hook for a bridge teleport");
        // A plain teleport leaves the passenger behind.
        Pig rider = helper.spawn(EntityType.PIG, new BlockPos(2, 2, 3));
        rider.startRiding(pig, true);
        require(helper, entity.passengers().size() == 1, "one passenger");
        entity.teleport(TeleportRequest.of(target.withRotation(0, 0), TeleportReason.PLUGIN));
        require(helper, entity.passengers().isEmpty(), "passenger stays behind");
        rider.discard();
        entity.remove();
        require(helper, pig.isRemoved() && !entity.isAlive(), "removed");
        helper.succeed();
    }

    /**
     * Gives a future that a worker thread completes real time instead of game ticks. A GameTest
     * server ticks as fast as it can, so a tick budget (1200 ticks used to be 60 s of game time)
     * ran out in about a second of wall time on a cold or busy machine while the destination chunk
     * was still being generated. Each poll that finds the future pending parks for a millisecond,
     * so the 20000-tick budget is a wall-clock budget of tens of seconds.
     */
    private static void awaitWallClock(CompletableFuture<?> future) {
        if (!future.isDone()) {
            java.util.concurrent.locks.LockSupport.parkNanos(1_000_000L);
        }
    }

    @GameTest(template = "empty", timeoutTicks = 20000)
    public static void entityTeleportsAcrossDimensionsAsync(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Optional<WorldBridge> nether = bridge.worlds().byKey(NETHER);
        require(helper, nether.isPresent(), "the nether is loaded in the test server");
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos(2, 2, 2));
        EntityBridge entity = bridge.entity(pig);
        UUID id = entity.uuid();
        LocationRecord inNether = new LocationRecord(NETHER, 9000.5, 70, 9000.5, 0, 0);
        CompletableFuture<Boolean> done =
                entity.teleportAsync(TeleportRequest.of(inNether, TeleportReason.PLUGIN));
        require(helper, !done.isDone(), "teleportAsync waits for the destination chunk");
        helper.succeedWhen(() -> {
            awaitWallClock(done);
            require(helper, done.isDone(), "teleportAsync pending");
            require(helper, done.join(), "teleportAsync moved the pig");
            // The game built a new object in the nether; the wrapper follows the UUID.
            require(helper, entity.worldKey().equals(NETHER), "world " + entity.worldKey());
            require(helper, nether.get().entity(id).isPresent(), "found in the nether");
            require(helper, pig.isRemoved(), "the old object is gone");
            entity.remove();
        });
    }

    @GameTest(template = "empty")
    public static void playerStateReadsAndWrites(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer mock = mockPlayer(helper);
        try {
            PlayerBridge player = bridge.wrap(mock);
            player.setGameMode(GameModeKind.SURVIVAL);
            require(helper, player.gameMode() == GameModeKind.SURVIVAL, "survival");
            player.setGameMode(GameModeKind.CREATIVE);
            require(helper, player.gameMode() == GameModeKind.CREATIVE, "creative");
            player.setGameMode(GameModeKind.SURVIVAL);
            player.setFoodLevel(33);
            require(helper, player.foodLevel() == 20, "food is clamped to 20");
            player.setFoodLevel(7);
            player.setSaturation(100f);
            require(
                    helper,
                    player.foodLevel() == 7 && player.saturation() == 7f,
                    "saturation clamps to food");
            player.setAllowFlight(true);
            player.setFlying(true);
            require(helper, player.allowFlight() && player.isFlying(), "flying");
            player.setAllowFlight(false);
            require(helper, !player.isFlying(), "no flight without permission");
            require(helper, player.isAlive() && player.maxHealth() == 20, "alive, 20 half hearts");
            player.setHealth(5);
            require(helper, player.health() == 5, "health");
            require(helper, player.location().worldKey().equals(OVERWORLD), "player world");
            require(
                    helper,
                    overworld(helper).players().stream()
                            .anyMatch(p -> p.uuid().equals(player.uuid())),
                    "in the world's players");
            require(helper, player.respawnPoint().isEmpty(), "no respawn point set");
            require(helper, player.nativeHandle() == mock, "native handle");
        } finally {
            removePlayer(helper, mock);
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void healthZeroKillsThroughTheDeathPathAndFiresTheHook(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        List<EntityDeath> deaths = new ArrayList<>();
        Subscription sub = bridge.entityHooks().death().subscribe(deaths::add);
        try {
            Pig pig = helper.spawn(EntityType.PIG, new BlockPos(2, 2, 2));
            ((LivingEntityBridge) bridge.entity(pig)).setHealth(0);
            require(helper, deaths.size() == 1, "one death event, got " + deaths.size());
            require(helper, deaths.get(0).entity().uuid().equals(pig.getUUID()), "the pig died");
            require(
                    helper,
                    deaths.get(0).damageTypeKey().equals("minecraft:generic"),
                    "damage type " + deaths.get(0).damageTypeKey());
        } finally {
            sub.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void spawnHookCancelsOnlyWithSubscribers(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        // No "no subscriber at first" check: tests share the hook and run side by side.
        Pig free = helper.spawn(EntityType.PIG, new BlockPos(1, 2, 1));
        require(
                helper,
                !free.isRemoved() && helper.getLevel().getEntity(free.getUUID()) != null,
                "spawns freely");
        AtomicInteger seen = new AtomicInteger();
        Pig cancelled = EntityType.PIG.create(helper.getLevel());
        // Tests run side by side and share the hook: only this test's pig counts and is cancelled.
        Subscription sub =
                bridge.entityHooks()
                        .spawn()
                        .subscribe((EntitySpawn spawn) -> {
                            if (spawn.entity().uuid().equals(cancelled.getUUID())) {
                                seen.incrementAndGet();
                                spawn.cancelled(true);
                            }
                        });
        try {
            cancelled.moveTo(helper.absoluteVec(new Vec3(2, 2, 2)));
            boolean added = helper.getLevel().addFreshEntity(cancelled);
            require(helper, seen.get() == 1, "the hook saw the spawn");
            require(
                    helper,
                    !added && helper.getLevel().getEntity(cancelled.getUUID()) == null,
                    "cancelled spawn is absent");
        } finally {
            sub.close();
        }
        free.discard();
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void teleportHookMapsReasonAndHonoursChanges(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos(2, 2, 2));
        List<EntityTeleport> seen = new ArrayList<>();
        Subscription sub =
                bridge.entityHooks()
                        .teleport()
                        .subscribe(t -> {
                            seen.add(t);
                            if (t.to().x() > 1000) {
                                t.cancelled(true);
                            } else {
                                t.to(
                                        new LocationRecord(
                                                t.to().worldKey(),
                                                7,
                                                t.to().y(),
                                                t.to().z(),
                                                0,
                                                0));
                            }
                        });
        try {
            EntityTeleportEvent.TeleportCommand moved =
                    new EntityTeleportEvent.TeleportCommand(pig, 100, 64, 100);
            NeoForge.EVENT_BUS.post(moved);
            require(
                    helper,
                    seen.size() == 1 && seen.get(0).reason() == TeleportReason.COMMAND,
                    "command reason");
            require(
                    helper,
                    moved.getTargetX() == 7 && !moved.isCanceled(),
                    "changed destination is applied");
            EntityTeleportEvent.ChorusFruit blocked =
                    new EntityTeleportEvent.ChorusFruit(pig, 5000, 64, 0);
            NeoForge.EVENT_BUS.post(blocked);
            require(
                    helper,
                    blocked.isCanceled() && seen.get(1).reason() == TeleportReason.CHORUS_FRUIT,
                    "cancel is applied");
            bridge.entityHooksSuppressed(true, pig);
            NeoForge.EVENT_BUS.post(new EntityTeleportEvent.TeleportCommand(pig, 1, 64, 1));
            bridge.entityHooksSuppressed(false, pig);
            require(helper, seen.size() == 2, "suppressed events do not reach plugins");
        } finally {
            sub.close();
        }
        pig.discard();
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void respawnHookRelocatesTheRespawn(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        ServerPlayer mock = mockPlayer(helper);
        AtomicReference<PlayerRespawn> seen = new AtomicReference<>();
        Subscription sub =
                bridge.hooks()
                        .respawn()
                        .subscribe(respawn -> {
                            seen.set(respawn);
                            LocationRecord at = respawn.location();
                            respawn.location(
                                    new LocationRecord(at.worldKey(), 12.5, at.y(), 34.5, 45, 0));
                        });
        try {
            DimensionTransition original =
                    new DimensionTransition(
                            helper.getLevel(),
                            new Vec3(1, 70, 1),
                            Vec3.ZERO,
                            0,
                            0,
                            DimensionTransition.DO_NOTHING);
            PlayerRespawnPositionEvent event =
                    new PlayerRespawnPositionEvent(mock, original, false);
            NeoForge.EVENT_BUS.post(event);
            require(helper, seen.get() != null, "the hook fired");
            require(helper, seen.get().cause() == RespawnCause.DEATH, "cause");
            Vec3 pos = event.getDimensionTransition().pos();
            require(
                    helper,
                    pos.x == 12.5 && pos.z == 34.5 && event.getDimensionTransition().yRot() == 45,
                    "location changed");
            // A plugin that moves nothing leaves the event's transition alone.
            sub.close();
            seen.set(null);
            sub = bridge.hooks().respawn().subscribe(seen::set);
            PlayerRespawnPositionEvent untouched =
                    new PlayerRespawnPositionEvent(mock, original, true);
            NeoForge.EVENT_BUS.post(untouched);
            require(
                    helper,
                    untouched.getDimensionTransition() == original,
                    "an unchanged location writes nothing");
            require(helper, seen.get().cause() == RespawnCause.END_PORTAL, "end portal cause");
        } finally {
            sub.close();
            removePlayer(helper, mock);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 20000)
    public static void playerChangedWorldHookFiresAfterTheMove(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        Optional<WorldBridge> nether = bridge.worlds().byKey(NETHER);
        require(helper, nether.isPresent(), "the nether is loaded in the test server");
        ServerPlayer mock = mockPlayer(helper);
        AtomicReference<PlayerChangedWorld> seen = new AtomicReference<>();
        // Only this player: other tests of the batch move players between worlds as well.
        Subscription sub =
                bridge.hooks()
                        .changedWorld()
                        .subscribe(event -> {
                            if (event.player().uuid().equals(mock.getUUID())) {
                                seen.set(event);
                            }
                        });
        PlayerBridge player = bridge.wrap(mock);
        CompletableFuture<Boolean> moved =
                player.teleportAsync(
                        TeleportRequest.of(
                                new LocationRecord(NETHER, 8.5, 70, 8.5, 0, 0),
                                TeleportReason.PLUGIN));
        helper.succeedWhen(() -> {
            awaitWallClock(moved);
            require(helper, moved.isDone(), "teleport pending");
            try {
                require(helper, moved.join(), "the player moved");
                require(
                        helper,
                        seen.get() != null && seen.get().fromWorldKey().equals(OVERWORLD),
                        "from world");
                require(
                        helper,
                        seen.get().player().worldKey().equals(NETHER),
                        "already in the new world");
                require(
                        helper,
                        nether.get().players().stream()
                                .anyMatch(p -> p.uuid().equals(player.uuid())),
                        "listed in the nether");
            } finally {
                sub.close();
                removePlayer(helper, mock);
            }
        });
    }

    @GameTest(template = "empty")
    public static void offThreadReadsAreSnapshotsAndMutationsThrow(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        WorldBridge world = overworld(helper);
        Pig pig = helper.spawn(EntityType.PIG, new BlockPos(2, 2, 2));
        EntityBridge entity = bridge.entity(pig);
        LocationRecord seen = offThread(entity::location);
        require(helper, seen.worldKey().equals(OVERWORLD), "off-thread location");
        require(helper, offThread(world::isRaining) == world.isRaining(), "off-thread weather");
        require(helper, offThread(() -> world.players().size()) >= 0, "off-thread players");
        require(
                helper,
                offThread(() -> world.isChunkLoaded(0, 0)) != null,
                "off-thread chunk check");
        String message =
                offThread(() -> {
                    try {
                        entity.setVelocity(Vec3d.ZERO);
                        return "no exception";
                    } catch (IllegalStateException e) {
                        return e.getMessage();
                    }
                });
        require(helper, "Asynchronous entity velocity!".equals(message), "message: " + message);
        // The first off-thread entity read asks for a mirror; later reads see the entity.
        offThread(() -> world.entities().size());
        helper.succeedWhen(() -> {
            require(
                    helper,
                    offThread(() -> world.entity(pig.getUUID()).isPresent()),
                    "the mirror has the pig");
            require(
                    helper,
                    offThread(() ->
                            world.entities().stream()
                                    .anyMatch(e -> e.uuid().equals(pig.getUUID()))),
                    "the mirror list has the pig");
            pig.discard();
        });
    }

    /**
     * A refused move (a mod vetoes the dimension travel) leaves the entity riding and its passenger
     * aboard.
     */
    @GameTest(template = "empty")
    public static void vetoedTeleportKeepsVehicleAndPassengers(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        require(helper, bridge.worlds().byKey(NETHER).isPresent(), "the nether is loaded");
        Pig mount = helper.spawn(EntityType.PIG, new BlockPos(2, 2, 2));
        Pig subject = helper.spawn(EntityType.PIG, new BlockPos(2, 2, 2));
        Pig passenger = helper.spawn(EntityType.PIG, new BlockPos(2, 2, 2));
        subject.startRiding(mount, true);
        passenger.startRiding(subject, true);
        Consumer<EntityTravelToDimensionEvent> veto = event -> event.setCanceled(true);
        NeoForge.EVENT_BUS.addListener(veto);
        boolean moved;
        try {
            moved =
                    bridge.entity(subject)
                            .teleport(
                                    TeleportRequest.of(
                                            new LocationRecord(NETHER, 8.5, 70, 8.5, 0, 0),
                                            TeleportReason.PLUGIN));
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
        }
        require(helper, !moved, "a vetoed move reports false");
        require(helper, subject.getVehicle() == mount, "still riding");
        require(helper, passenger.getVehicle() == subject, "passenger still aboard");
        require(helper, subject.level() == helper.getLevel(), "did not move");
        passenger.discard();
        subject.discard();
        mount.discard();
        helper.succeed();
    }

    /** Measures what the chunk listeners cost per chunk event once plugins run. */
    @GameTest(template = "empty", timeoutTicks = 1200)
    public static void chunkEventListenerCost(GameTestHelper helper) {
        ErisGameBridge bridge = bridge(helper);
        LevelChunk chunk = helper.getLevel().getChunkAt(helper.absolutePos(BlockPos.ZERO));
        int warmup = 20_000;
        int runs = 200_000;
        for (int i = 0; i < warmup; i++) {
            NeoForge.EVENT_BUS.post(new ChunkEvent.Unload(chunk));
            NeoForge.EVENT_BUS.post(new ChunkEvent.Load(chunk, false));
        }
        long start = System.nanoTime();
        for (int i = 0; i < runs; i++) {
            NeoForge.EVENT_BUS.post(new ChunkEvent.Unload(chunk));
            NeoForge.EVENT_BUS.post(new ChunkEvent.Load(chunk, false));
        }
        double perEvent = (System.nanoTime() - start) / (2.0 * runs);
        McWorld world = bridge.mcWorlds().forLevel(helper.getLevel());
        long direct = System.nanoTime();
        for (int i = 0; i < runs; i++) {
            world.chunkUnloaded(1, 1);
            world.chunkLoaded(1, 1);
        }
        double perSetOp = (System.nanoTime() - direct) / (2.0 * runs);
        world.chunkUnloaded(1, 1);
        org.slf4j.LoggerFactory.getLogger("eris-test")
                .info(
                        "ERIS-BENCH chunk event post with the bridge listeners: {} ns/event; set update alone: {} ns",
                        String.format("%.1f", perEvent),
                        String.format("%.1f", perSetOp));
        require(
                helper,
                world.isChunkLoaded(chunk.getPos().x, chunk.getPos().z),
                "chunk still tracked");
        helper.succeed();
    }
}
