// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.EntityLifeSupport;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The hooks of ADR-071 track A3 on the real game: entities added, removed, discarded, tracked and
 * untracked, and the origin of a spawn. Handlers change the world from inside on purpose: nothing
 * may hang or break the game's own walks. Tests have batches of their own, the hooks are global;
 * those of a chunk promotion share one, their handlers pick their own entities.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class EntityLifeGameTests {

    private EntityLifeGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static ChunkPos farChunk() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return new ChunkPos(random.nextInt(2_000, 500_000), random.nextInt(2_000, 500_000));
    }

    private static Entity handle(dev.brms.eris.bridge.EntityBridge entity) {
        return ((McEntity) entity).handle();
    }

    /** Records every report about the entities of {@code watched}, in order. */
    private static List<Subscription> record(
            GameTestHelper helper,
            List<String> seen,
            java.util.function.Predicate<Entity> watched) {
        var hooks = bridge(helper).entityHooks();
        List<Subscription> subscriptions = new ArrayList<>();
        subscriptions.add(
                hooks.added()
                        .subscribe(added -> {
                            if (watched.test(handle(added.entity()))) {
                                seen.add("added");
                            }
                        }));
        subscriptions.add(
                hooks.removed()
                        .subscribe(removed -> {
                            if (watched.test(handle(removed.entity()))) {
                                seen.add("removed");
                            }
                        }));
        subscriptions.add(
                hooks.discarded()
                        .subscribe(discard -> {
                            if (watched.test(handle(discard.entity()))) {
                                seen.add("discard " + discard.cause());
                            }
                        }));
        return subscriptions;
    }

    private static void close(List<Subscription> subscriptions) {
        subscriptions.forEach(Subscription::close);
    }

    @GameTest(template = "empty", batch = "eris_life_causes")
    public static void theCausesAreTheGamesOwn(GameTestHelper helper) {
        List<String> seen = new ArrayList<>();
        List<Subscription> subscriptions =
                record(helper, seen, entity -> entity.getTags().contains("eris_life"));
        try {
            Entity pig = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(1, 2, 1));
            // Tagged after the add: the add report of this one is not recorded.
            pig.addTag("eris_life");
            pig.discard();
            require(helper, seen.equals(List.of("discard DISCARD", "removed")), "discard " + seen);
            seen.clear();

            Entity cow = EntityType.COW.create(helper.getLevel());
            cow.addTag("eris_life");
            cow.setPos(helper.absoluteVec(new Vec3(1, 2, 1)));
            helper.getLevel().addFreshEntity(cow);
            require(helper, seen.equals(List.of("added")), "add " + seen);
            seen.clear();
            cow.discard();
            seen.clear();
            Entity killed = helper.spawn(EntityType.ARMOR_STAND, new BlockPos(1, 2, 1));
            killed.addTag("eris_life");
            killed.kill();
            require(helper, seen.get(0).equals("discard DEATH"), "kill " + seen);
            seen.clear();

            Entity sheep = helper.spawnWithNoFreeWill(EntityType.SHEEP, new BlockPos(2, 2, 2));
            sheep.addTag("eris_life");
            bridge(helper).entity(sheep).remove();
            require(helper, seen.get(0).equals("discard PLUGIN"), "plugin " + seen);
            seen.clear();

            ItemEntity first = item(helper, new ItemStack(Items.DIAMOND, 1));
            ItemEntity second = item(helper, new ItemStack(Items.DIAMOND, 1));
            seen.clear();
            for (int i = 0; i < 80 && !first.isRemoved() && !second.isRemoved(); i++) {
                first.tick();
            }
            require(helper, seen.contains("discard MERGE"), "merge " + seen);
            seen.clear();
            ItemEntity left = first.isRemoved() ? second : first;
            left.lifespan = 1;
            left.tick();
            left.tick();
            require(helper, seen.contains("discard DESPAWN"), "despawn " + seen);
            seen.clear();

            ItemEntity falling = item(helper, new ItemStack(Items.STICK));
            seen.clear();
            falling.setPos(
                    falling.getX(), helper.getLevel().getMinBuildHeight() - 100, falling.getZ());
            falling.tick();
            require(helper, seen.contains("discard OUT_OF_WORLD"), "void " + seen);
        } finally {
            close(subscriptions);
        }
        helper.succeed();
    }

    private static ItemEntity item(GameTestHelper helper, ItemStack stack) {
        Vec3 at = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
        ItemEntity item = new ItemEntity(helper.getLevel(), at.x, at.y, at.z, stack, 0, 0, 0);
        item.addTag("eris_life");
        helper.getLevel().addFreshEntity(item);
        return item;
    }

    /** A handler that changes entities and loads chunks while the game adds and removes. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_life_add")
    public static void aHandlerMayChangeTheWorldDuringAddAndRemove(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var hooks = bridge(helper).entityHooks();
        List<Entity> spawned = new ArrayList<>();
        ChunkPos far = farChunk();
        Subscription added =
                hooks.added()
                        .subscribe(report -> {
                            Entity entity = handle(report.entity());
                            if (entity.getTags().contains("eris_self")) {
                                level.getChunk(far.x, far.z);
                                entity.discard();
                                Entity other = EntityType.ARMOR_STAND.create(level);
                                other.addTag("eris_child");
                                other.setPos(entity.position());
                                level.addFreshEntity(other);
                                spawned.add(other);
                            }
                        });
        Subscription removed =
                hooks.removed()
                        .subscribe(report -> {
                            if (handle(report.entity()).getTags().contains("eris_self")) {
                                level.getChunk(far.x + 1, far.z);
                            }
                        });
        try {
            Entity stand = EntityType.ARMOR_STAND.create(level);
            stand.addTag("eris_self");
            stand.setPos(helper.absoluteVec(new Vec3(1, 2, 1)));
            level.addFreshEntity(stand);
            require(helper, stand.isRemoved(), "the handler's discard did not apply");
            require(helper, level.getEntity(stand.getUUID()) == null, "still in the level");
            require(helper, spawned.size() == 1, "one child, got " + spawned.size());
            require(helper, level.getEntity(spawned.get(0).getUUID()) != null, "child not added");
            spawned.get(0).discard();
        } finally {
            added.close();
            removed.close();
        }
        helper.runAfterDelay(5, helper::succeed);
    }

    /** Chunk unload and load, with handlers that load other chunks and spawn. */
    @GameTest(template = "empty", timeoutTicks = 2400, batch = "eris_life_unload")
    public static void unloadAndLoadWithAHandlerThatLoadsChunks(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos pos = farChunk();
        ChunkPos other = farChunk();
        level.setChunkForced(pos.x, pos.z, true);
        level.getChunk(pos.x, pos.z);
        BlockPos at = new BlockPos(pos.getMinBlockX() + 3, 100, pos.getMinBlockZ() + 3);
        level.setBlock(at.below(), Blocks.STONE.defaultBlockState(), 2);
        List<String> seen = new ArrayList<>();
        Entity stand = EntityType.ARMOR_STAND.create(level);
        stand.addTag("eris_unload");
        stand.setPos(Vec3.atBottomCenterOf(at));
        java.util.UUID id = stand.getUUID();
        int[] state = new int[1];
        List<Subscription> subscriptions = new ArrayList<>();
        helper.succeedWhen(() -> {
            if (state[0] == 0) {
                require(helper, level.areEntitiesLoaded(pos.toLong()), "entities not loaded yet");
                level.addFreshEntity(stand);
                subscriptions.addAll(record(helper, seen, e -> e.getUUID().equals(id)));
                var hooks = bridge(helper).entityHooks();
                subscriptions.add(
                        hooks.discarded()
                                .subscribe(discard -> {
                                    if (handle(discard.entity()).getUUID().equals(id)) {
                                        level.getChunk(other.x, other.z);
                                        Entity extra = EntityType.ARMOR_STAND.create(level);
                                        extra.setPos(helper.absoluteVec(new Vec3(1, 2, 1)));
                                        level.addFreshEntity(extra);
                                        extra.discard();
                                    }
                                }));
                subscriptions.add(
                        hooks.removed()
                                .subscribe(report -> {
                                    if (handle(report.entity()).getUUID().equals(id)) {
                                        level.getChunk(other.x + 2, other.z);
                                    }
                                }));
                level.setChunkForced(pos.x, pos.z, false);
                state[0] = 1;
                helper.fail("unloading");
            }
            if (state[0] == 1) {
                require(helper, seen.contains("discard UNLOAD"), "no unload yet " + seen);
                require(helper, seen.contains("removed"), "no removal " + seen);
                seen.clear();
                level.setChunkForced(pos.x, pos.z, true);
                state[0] = 2;
                helper.fail("loading");
            }
            require(helper, seen.contains("added"), "no add from disk " + seen);
            require(helper, level.getEntity(id) != null, "not loaded");
            close(subscriptions);
            level.getEntity(id).discard();
            level.setChunkForced(pos.x, pos.z, false);
        });
    }

    @GameTest(template = "empty", timeoutTicks = 400, batch = "eris_life_travel")
    public static void aChangeOfDimensionDiscardsNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerLevel nether = level.getServer().getLevel(Level.NETHER);
        List<String> seen = new ArrayList<>();
        Entity stand = helper.spawn(EntityType.ARMOR_STAND, new BlockPos(1, 2, 1));
        java.util.UUID id = stand.getUUID();
        List<Subscription> subscriptions = new ArrayList<>();
        nether.setChunkForced(0, 0, true);
        // The arrival is reported once the neighbours are full too. They generate off the server
        // thread and the GameTest server does not pace its ticks, so a timeout in ticks is no time
        // for them.
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                nether.getChunk(x, z);
            }
        }
        Entity[] moved = new Entity[1];
        helper.succeedWhen(() -> {
            if (moved[0] == null) {
                require(
                        helper,
                        nether.isPositionEntityTicking(new BlockPos(8, 100, 8)),
                        "the destination is not ready");
                subscriptions.addAll(record(helper, seen, e -> e.getUUID().equals(id)));
                moved[0] =
                        stand.changeDimension(
                                new DimensionTransition(
                                        nether,
                                        new Vec3(8, 100, 8),
                                        Vec3.ZERO,
                                        0,
                                        0,
                                        DimensionTransition.DO_NOTHING));
                require(helper, moved[0] != null, "did not travel");
            }
            // The arrival is reported when the section becomes accessible.
            require(helper, seen.equals(List.of("removed", "added")), "reports " + seen);
            close(subscriptions);
            moved[0].discard();
            nether.setChunkForced(0, 0, false);
        });
    }

    @SuppressWarnings("removal") // the only way to a mock player that is in the level
    private static ServerPlayer viewer(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Vec3 at = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
        player.connection.teleport(at.x, at.y, at.z, 0, 0);
        helper.getLevel().getChunkSource().move(player);
        // Nobody answers for this client: without it the chunks after the first batch wait.
        helper.onEachTick(() -> player.connection.chunkSender.onChunkBatchReceivedByClient(64));
        return player;
    }

    private static void leave(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    /** A refused pig is not paired, a handler may remove and spawn, untrack follows. */
    @GameTest(template = "empty", timeoutTicks = 400, batch = "eris_life_track")
    public static void trackingIsAskedRefusedAndReported(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var hooks = bridge(helper).hooks();
        ServerPlayer player = viewer(helper);
        List<String> asked = new ArrayList<>();
        List<String> paired = new ArrayList<>();
        List<String> gone = new ArrayList<>();
        java.util.function.Consumer<PlayerEvent.StartTracking> pairing =
                event -> {
                    if (event.getEntity() == player && !event.getTarget().getTags().isEmpty()) {
                        paired.add(event.getTarget().getTags().iterator().next());
                    }
                };
        NeoForge.EVENT_BUS.addListener(pairing);
        Subscription track =
                hooks.track()
                        .subscribe(request -> {
                            Entity entity = handle(request.entity());
                            if (handle(request.player()) != player || entity.getTags().isEmpty()) {
                                return;
                            }
                            String tag = entity.getTags().iterator().next();
                            asked.add(tag);
                            switch (tag) {
                                case "refused" -> request.cancelled(true);
                                case "doomed" -> {
                                    entity.discard();
                                    spawnTagged(helper, "child");
                                }
                                default -> {}
                            }
                        });
        Subscription untrack =
                hooks.untrack()
                        .subscribe(report -> {
                            Entity entity = handle(report.entity());
                            if (handle(report.player()) == player && !entity.getTags().isEmpty()) {
                                gone.add(entity.getTags().iterator().next());
                                // A write from inside a walk of the trackers.
                                if (entity.getTags().contains("plain")) {
                                    spawnTagged(helper, "late");
                                }
                            }
                        });
        int[] state = new int[1];
        List<Entity> mine = new ArrayList<>();
        helper.onEachTick(() -> {
            if (state[0] == 0 && level.getServer().getTickCount() % 5 == 0) {
                mine.add(spawnTagged(helper, "plain"));
                mine.add(spawnTagged(helper, "refused"));
                mine.add(spawnTagged(helper, "doomed"));
                state[0] = 1;
            } else if (state[0] == 1 && asked.contains("child") && paired.contains("child")) {
                require(helper, paired.contains("plain"), "plain not paired " + paired);
                require(helper, !paired.contains("refused"), "refused was paired");
                require(helper, !paired.contains("doomed"), "a removed entity was paired");
                require(
                        helper,
                        asked.stream().filter("refused"::equals).count() == 1,
                        "asked again " + asked);
                mine.forEach(Entity::discard);
                state[0] = 2;
            } else if (state[0] == 2 && gone.contains("plain") && asked.contains("late")) {
                track.close();
                untrack.close();
                NeoForge.EVENT_BUS.unregister(pairing);
                level.getEntities()
                        .getAll()
                        .forEach(entity -> {
                            if (entity.getTags().contains("child")
                                    || entity.getTags().contains("late")) {
                                mine.add(entity);
                            }
                        });
                mine.forEach(Entity::discard);
                leave(helper, player);
                helper.succeed();
                state[0] = 3;
            }
        });
    }

    /**
     * A tracker dropped while its question waits (a chunk that stops being accessible) is not
     * paired through: the client would keep a ghost.
     */
    @GameTest(template = "empty", timeoutTicks = 400, batch = "eris_life_stale")
    public static void aDroppedTrackerIsNotPaired(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = viewer(helper);
        List<Entity> mine = new ArrayList<>();
        List<Entity> dropped = new ArrayList<>();
        List<Entity> paired = new ArrayList<>();
        java.util.function.Consumer<PlayerEvent.StartTracking> pairing =
                event -> {
                    if (event.getEntity() == player && mine.contains(event.getTarget())) {
                        paired.add(event.getTarget());
                    }
                };
        NeoForge.EVENT_BUS.addListener(pairing);
        Subscription[] track = new Subscription[1];
        int[] ticks = new int[1];
        helper.onEachTick(() -> {
            ticks[0]++;
            // Once the player's chunks are sent.
            if (ticks[0] == 40) {
                track[0] =
                        bridge(helper)
                                .hooks()
                                .track()
                                .subscribe(request -> {
                                    Entity entity = handle(request.entity());
                                    if (mine.contains(entity) && dropped.isEmpty()) {
                                        Entity other = mine.get(entity == mine.get(0) ? 1 : 0);
                                        dropped.add(other);
                                        drop(level, other);
                                    }
                                });
                // Both questions wait for the same delivery.
                EntityLifeSupport.enter();
                mine.add(spawnTagged(helper, "one"));
                mine.add(spawnTagged(helper, "two"));
                EntityLifeSupport.exit();
                boolean asked = !dropped.isEmpty();
                boolean ghost = asked && paired.contains(dropped.get(0));
                int shown = paired.size();
                track[0].close();
                NeoForge.EVENT_BUS.unregister(pairing);
                mine.forEach(Entity::discard);
                leave(helper, player);
                require(helper, asked, "nothing was asked");
                require(helper, !ghost, "paired through a dropped tracker");
                require(helper, shown == 1, "one entity shown, got " + shown);
                helper.succeed();
            }
        });
    }

    /** What an inaccessible chunk does to the tracker, leaving the entity in the level. */
    private static void drop(ServerLevel level, Entity entity) {
        try {
            var remove =
                    net.minecraft.server.level.ChunkMap.class.getDeclaredMethod(
                            "removeEntity", Entity.class);
            remove.setAccessible(true);
            remove.invoke(level.getChunkSource().chunkMap, entity);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A mob read back from data keeps its saved spawn type, which is not why it spawns now. */
    @GameTest(template = "empty", batch = "eris_life_type")
    public static void aMobFromDataHasNoSpawnReason(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<String> origins = new ArrayList<>();
        Entity pig = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(1, 2, 1));
        var data = new net.minecraft.nbt.CompoundTag();
        pig.save(data);
        data.putString("neoforge:spawn_type", "NATURAL");
        pig.discard();
        try (Subscription spawn =
                bridge(helper)
                        .entityHooks()
                        .spawn()
                        .subscribe((EntitySpawn request) ->
                                origins.add(
                                        request.origin()
                                                .map(source -> source.reason())
                                                .orElse("none")))) {
            data.remove("UUID");
            Entity copy = EntityType.loadEntityRecursive(data, level, loaded -> loaded);
            level.addFreshEntity(copy);
            copy.discard();
        }
        require(helper, origins.equals(List.of("none")), "origins " + origins);
        helper.succeed();
    }

    /** A handler of the add of a respawned player reads the new player, not the dead one. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_life_respawn")
    public static void theRespawnedPlayerIsReadAsAlive(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = viewer(helper);
        List<String> seen = new ArrayList<>();
        ServerPlayer[] respawned = new ServerPlayer[1];
        // The wrapper a plugin would have since the join.
        var known = (dev.brms.eris.bridge.LivingEntityBridge) bridge(helper).entity(player);
        Subscription added =
                bridge(helper)
                        .entityHooks()
                        .added()
                        .subscribe(report -> {
                            Entity entity = handle(report.entity());
                            if (entity instanceof ServerPlayer now
                                    && now != player
                                    && now.getUUID().equals(player.getUUID())) {
                                var fresh =
                                        (dev.brms.eris.bridge.LivingEntityBridge) report.entity();
                                seen.add("new " + (fresh.health() > 0));
                                seen.add("kept " + (known.health() > 0));
                            }
                        });
        // Back next to the test, in a chunk whose entities are tracked.
        player.setRespawnPosition(
                level.dimension(), helper.absolutePos(new BlockPos(1, 2, 1)), 0, true, false);
        player.setHealth(0);
        respawned[0] =
                level.getServer()
                        .getPlayerList()
                        .respawn(player, false, Entity.RemovalReason.KILLED);
        added.close();
        leave(helper, respawned[0]);
        require(helper, seen.equals(List.of("new true", "kept true")), "read " + seen);
        helper.succeed();
    }

    /**
     * A mod that adds an entity while a chunk is being promoted: the add is reported later. A
     * handler asked inside the promotion that loads another chunk would hang the server, which the
     * watchdog turns into a failed run.
     */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_life_promotion")
    public static void anAddInsideAChunkPromotionIsReportedLater(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos promoted = farChunk();
        ChunkPos other = farChunk();
        Vec3 here = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
        boolean[] inside = new boolean[1];
        List<Boolean> reported = new ArrayList<>();
        Entity stand = EntityType.ARMOR_STAND.create(level);
        stand.setPos(here);
        Subscription added =
                bridge(helper)
                        .entityHooks()
                        .added()
                        .subscribe(report -> {
                            if (handle(report.entity()) == stand) {
                                reported.add(inside[0]);
                                level.getChunk(other.x, other.z);
                            }
                        });
        java.util.function.Consumer<net.neoforged.neoforge.event.level.ChunkEvent.Load> mod =
                event -> {
                    if (event.getLevel() == level && event.getChunk().getPos().equals(promoted)) {
                        inside[0] = true;
                        level.addFreshEntity(stand);
                        inside[0] = false;
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                net.neoforged.neoforge.event.level.ChunkEvent.Load.class, mod);
        Thread watchdog = watchdog();
        try {
            level.getChunk(promoted.x, promoted.z);
        } finally {
            watchdog.interrupt();
            NeoForge.EVENT_BUS.unregister(mod);
        }
        helper.succeedWhen(() -> {
            require(helper, !reported.isEmpty(), "not reported yet");
            added.close();
            stand.discard();
            require(helper, reported.equals(List.of(false)), "inside the load: " + reported);
        });
    }

    /** Runs {@code mod} as a mod's listener of the promotion of a new chunk, under the watchdog. */
    private static void duringPromotion(GameTestHelper helper, Runnable mod) {
        ServerLevel level = helper.getLevel();
        ChunkPos promoted = farChunk();
        boolean[] ran = new boolean[1];
        java.util.function.Consumer<net.neoforged.neoforge.event.level.ChunkEvent.Load> listener =
                event -> {
                    if (event.getLevel() == level && event.getChunk().getPos().equals(promoted)) {
                        ran[0] = true;
                        mod.run();
                    }
                };
        NeoForge.EVENT_BUS.addListener(
                net.neoforged.neoforge.event.level.ChunkEvent.Load.class, listener);
        Thread watchdog = watchdog();
        try {
            level.getChunk(promoted.x, promoted.z);
        } finally {
            watchdog.interrupt();
            NeoForge.EVENT_BUS.unregister(listener);
        }
        require(helper, ran[0], "the chunk was not promoted");
    }

    /** As a teleport does: a chunk that is not loaded yet. */
    private static void loadAnotherChunk(ServerLevel level) {
        ChunkPos other = farChunk();
        level.getChunk(other.x, other.z);
    }

    private static Entity stand(GameTestHelper helper) {
        Entity stand = EntityType.ARMOR_STAND.create(helper.getLevel());
        stand.setPos(helper.absoluteVec(new Vec3(1.5, 2, 1.5)));
        return stand;
    }

    /**
     * A spawn inside a promotion is not asked about, the entity joins and is reported later; the
     * next spawn is asked about as usual.
     */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_life_promotion")
    public static void aSpawnInsideAChunkPromotionIsNotAskedAbout(GameTestHelper helper) {
        require(
                helper,
                dev.brms.eris.mc1211.platform.MixinAudit.isApplied("EntityLifeChunkFullMixin"),
                "EntityLifeChunkFullMixin was not applied");
        ServerLevel level = helper.getLevel();
        Entity inside = stand(helper);
        Entity after = stand(helper);
        List<String> asked = new ArrayList<>();
        boolean[] promoting = new boolean[1];
        List<Boolean> reported = new ArrayList<>();
        var hooks = bridge(helper).entityHooks();
        Subscription added =
                hooks.added()
                        .subscribe(report -> {
                            if (handle(report.entity()) == inside) {
                                reported.add(promoting[0]);
                            }
                        });
        try (Subscription spawn =
                hooks.spawn()
                        .subscribe((EntitySpawn request) -> {
                            Entity entity = handle(request.entity());
                            if (entity == inside) {
                                asked.add("inside");
                                loadAnotherChunk(level);
                            } else if (entity == after) {
                                asked.add("after");
                                request.cancelled(true);
                            }
                        })) {
            duringPromotion(
                    helper,
                    () -> {
                        promoting[0] = true;
                        level.addFreshEntity(inside);
                        promoting[0] = false;
                    });
            require(helper, asked.isEmpty(), "asked " + asked);
            require(helper, level.getEntity(inside.getUUID()) == inside, "not in the world");
            require(helper, !level.addFreshEntity(after), "the refused spawn was added");
            require(helper, asked.equals(List.of("after")), "asked " + asked);
        }
        helper.succeedWhen(() -> {
            require(helper, !reported.isEmpty(), "not reported yet");
            added.close();
            inside.discard();
            require(helper, reported.equals(List.of(false)), "inside the load: " + reported);
        });
    }

    /** The same for a lightning bolt, which has a hook of its own. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_life_promotion")
    public static void aStrikeInsideAChunkPromotionIsNotAskedAbout(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        net.minecraft.world.entity.LightningBolt inside = bolt(helper);
        net.minecraft.world.entity.LightningBolt after = bolt(helper);
        List<String> asked = new ArrayList<>();
        try (Subscription lightning =
                bridge(helper)
                        .worldHooks()
                        .lightning()
                        .subscribe(strike -> {
                            Entity entity = handle(strike.bolt());
                            if (entity == inside) {
                                asked.add("inside");
                                loadAnotherChunk(level);
                            } else if (entity == after) {
                                asked.add("after");
                                strike.cancelled(true);
                            }
                        })) {
            duringPromotion(helper, () -> level.addFreshEntity(inside));
            require(helper, asked.isEmpty(), "asked " + asked);
            require(helper, level.getEntity(inside.getUUID()) == inside, "not in the world");
            require(helper, !level.addFreshEntity(after), "the refused strike was added");
            require(helper, asked.equals(List.of("after")), "asked " + asked);
        }
        inside.discard();
        helper.succeed();
    }

    private static net.minecraft.world.entity.LightningBolt bolt(GameTestHelper helper) {
        var bolt = EntityType.LIGHTNING_BOLT.create(helper.getLevel());
        bolt.moveTo(helper.absoluteVec(new Vec3(1.5, 2, 1.5)));
        bolt.setVisualOnly(true);
        return bolt;
    }

    /** A mod that mounts two entities of the world inside a promotion: no mount is asked about. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_life_promotion")
    public static void aMountInsideAChunkPromotionIsNotAskedAbout(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Entity boat = helper.spawn(EntityType.BOAT, new BlockPos(1, 2, 1));
        Entity pig = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(1, 2, 1));
        boat.setNoGravity(true);
        List<String> asked = new ArrayList<>();
        boolean[] promoting = new boolean[1];
        boolean[] mounted = new boolean[1];
        try (Subscription mount =
                bridge(helper)
                        .entityHooks()
                        .vehicles()
                        .mount()
                        .subscribe(request -> {
                            if (handle(request.rider()) != pig) {
                                return;
                            }
                            if (promoting[0]) {
                                asked.add("inside");
                                loadAnotherChunk(level);
                            } else {
                                asked.add("after");
                                request.cancelled(true);
                            }
                        })) {
            duringPromotion(
                    helper,
                    () -> {
                        promoting[0] = true;
                        mounted[0] = pig.startRiding(boat, true);
                        promoting[0] = false;
                    });
            require(helper, mounted[0] && pig.getVehicle() == boat, "not mounted");
            require(helper, asked.isEmpty(), "asked " + asked);
            pig.stopRiding();
            require(helper, !pig.startRiding(boat, true), "the refused mount started");
            require(helper, asked.equals(List.of("after")), "asked " + asked);
        }
        pig.discard();
        boat.discard();
        helper.succeed();
    }

    /**
     * A player's action that loads a chunk and then spawns there: the promotion is over by then, so
     * the spawn is asked about and can be refused.
     */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_life_promotion")
    public static void aSpawnAfterAnActionLoadedItsChunkIsAsked(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos far = farChunk();
        BlockPos at = new BlockPos(far.getMinBlockX() + 8, 200, far.getMinBlockZ() + 8);
        ItemStack egg = new ItemStack(Items.COW_SPAWN_EGG, 2);
        var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, egg);
        List<Entity> asked = new ArrayList<>();
        require(helper, !level.hasChunk(far.x, far.z), "the chunk is loaded already");
        try (Subscription spawn =
                bridge(helper)
                        .entityHooks()
                        .spawn()
                        .subscribe((EntitySpawn request) -> {
                            Entity entity = handle(request.entity());
                            if (entity.getType() == EntityType.COW
                                    && entity.blockPosition().equals(at)) {
                                asked.add(entity);
                                request.cancelled(true);
                            }
                        })) {
            egg.useOn(
                    new net.minecraft.world.item.context.UseOnContext(
                            player,
                            net.minecraft.world.InteractionHand.MAIN_HAND,
                            new net.minecraft.world.phys.BlockHitResult(
                                    Vec3.atCenterOf(at),
                                    net.minecraft.core.Direction.UP,
                                    at,
                                    false)));
        }
        require(helper, level.hasChunk(far.x, far.z), "the action loaded no chunk");
        require(helper, asked.size() == 1, "asked " + asked.size());
        require(helper, level.getEntity(asked.get(0).getUUID()) == null, "the cow was added");
        require(helper, egg.getCount() == 2, "the egg was used");
        helper.succeed();
    }

    /** Halts the run, with the stack of the server thread, unless interrupted within 30 s. */
    private static Thread watchdog() {
        Thread server = Thread.currentThread();
        Thread watchdog =
                new Thread(() -> {
                    try {
                        Thread.sleep(30_000);
                    } catch (InterruptedException done) {
                        return;
                    }
                    var log = System.getLogger("eris-test");
                    log.log(System.Logger.Level.ERROR, "The server thread hangs in a promotion");
                    for (StackTraceElement frame : server.getStackTrace()) {
                        log.log(System.Logger.Level.ERROR, "  at {0}", frame);
                    }
                    Runtime.getRuntime().halt(77);
                });
        watchdog.setDaemon(true);
        watchdog.start();
        return watchdog;
    }

    /** A kick from the add of a respawning player waits until the game has listed it. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_life_kick")
    public static void aKickDuringARespawnWaits(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = viewer(helper);
        bridge(helper).entity(player);
        List<Boolean> openAfterKick = new ArrayList<>();
        Subscription added =
                bridge(helper)
                        .entityHooks()
                        .added()
                        .subscribe(report -> {
                            if (handle(report.entity()) instanceof ServerPlayer now
                                    && now != player
                                    && now.getUUID().equals(player.getUUID())) {
                                ((dev.brms.eris.bridge.PlayerBridge) report.entity()).kick("out");
                                openAfterKick.add(now.connection.getConnection().isConnected());
                            }
                        });
        player.setRespawnPosition(
                level.dimension(), helper.absolutePos(new BlockPos(1, 2, 1)), 0, true, false);
        player.setHealth(0);
        ServerPlayer now =
                level.getServer()
                        .getPlayerList()
                        .respawn(player, false, Entity.RemovalReason.KILLED);
        // As the packet listener does with what respawn answers.
        now.connection.player = now;
        added.close();
        require(helper, openAfterKick.equals(List.of(true)), "kicked at once " + openAfterKick);
        helper.succeedWhen(() -> {
            require(helper, !now.connection.getConnection().isConnected(), "not kicked yet");
            if (level.getServer().getPlayerList().getPlayers().contains(now)) {
                leave(helper, now);
            }
        });
    }

    private static Entity spawnTagged(GameTestHelper helper, String tag) {
        Entity stand = EntityType.ARMOR_STAND.create(helper.getLevel());
        stand.addTag(tag);
        stand.setPos(helper.absoluteVec(new Vec3(1.5, 2, 2.5)));
        helper.getLevel().addFreshEntity(stand);
        return stand;
    }

    /** A spawner gives the reason and its block; a refused mob does not appear. */
    @GameTest(template = "empty", timeoutTicks = 400, batch = "eris_life_spawner")
    public static void aSpawnerSaysWhereItsMobComesFrom(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = viewer(helper);
        BlockPos at = new BlockPos(3, 2, 3);
        helper.setBlock(at, Blocks.SPAWNER);
        SpawnerBlockEntity spawner = helper.getBlockEntity(at);
        var tag = spawner.saveWithoutMetadata(level.registryAccess());
        tag.putShort("Delay", (short) 5);
        tag.putShort("MinSpawnDelay", (short) 40);
        tag.putShort("MaxSpawnDelay", (short) 40);
        tag.putShort("SpawnCount", (short) 1);
        tag.putShort("RequiredPlayerRange", (short) 16);
        tag.putShort("SpawnRange", (short) 1);
        var entity = new net.minecraft.nbt.CompoundTag();
        entity.putString("id", "minecraft:armor_stand");
        var data = new net.minecraft.nbt.CompoundTag();
        data.put("entity", entity);
        tag.put("SpawnData", data);
        tag.put("SpawnPotentials", new net.minecraft.nbt.ListTag());
        spawner.loadWithComponents(tag, level.registryAccess());
        List<String> origins = new ArrayList<>();
        List<Entity> refused = new ArrayList<>();
        Subscription spawn =
                bridge(helper)
                        .entityHooks()
                        .spawn()
                        .subscribe((EntitySpawn request) -> {
                            var origin = request.origin().orElse(null);
                            if (origin == null || !origin.reason().equals("spawner")) {
                                return;
                            }
                            origins.add(
                                    origin.spawner().map(ref -> ref.pos().y()).orElse(-9999) + "");
                            request.cancelled(true);
                            refused.add(handle(request.entity()));
                        });
        helper.succeedWhen(() -> {
            require(helper, !origins.isEmpty(), "no spawn yet");
            require(
                    helper,
                    origins.get(0).equals(String.valueOf(helper.absolutePos(at).getY())),
                    "block " + origins);
            require(helper, level.getEntity(refused.get(0).getUUID()) == null, "refused but added");
            spawn.close();
            leave(helper, player);
            helper.setBlock(at, Blocks.AIR);
        });
    }
}
