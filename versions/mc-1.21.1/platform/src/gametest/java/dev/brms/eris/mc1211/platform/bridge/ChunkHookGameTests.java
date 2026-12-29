// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ChunkHooks;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.mc1211.platform.ChunkMixinSupport;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.UnlistedPlayers;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The chunk hooks of ADR-070 track K, on the real chunk system. Chunks are picked at random far
 * from the test area, because the world directory outlives a run. Each test has a batch of its own:
 * the hooks are global, so no other test listens or loads at the same time.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings("try") // a subscription is held open, not called
public final class ChunkHookGameTests {

    private static final TicketType<ChunkPos> HOLD =
            TicketType.create(
                    "eris_chunkhook_test", java.util.Comparator.comparingLong(ChunkPos::toLong));

    private ChunkHookGameTests() {}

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

    private static ChunkHooks chunks(GameTestHelper helper) {
        return bridge(helper).worldHooks().chunks();
    }

    private static ChunkPos farChunk() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return new ChunkPos(random.nextInt(2_000, 500_000), random.nextInt(2_000, 500_000));
    }

    private static BlockPos cell(ChunkPos chunk) {
        return new BlockPos(chunk.getMinBlockX() + 3, 80, chunk.getMinBlockZ() + 3);
    }

    private static boolean same(dev.brms.eris.bridge.ChunkBridge chunk, ChunkPos pos) {
        return chunk.coord().x() == pos.x && chunk.coord().z() == pos.z;
    }

    private static void eventually(GameTestHelper helper, Runnable check) {
        AtomicReference<String> broken = new AtomicReference<>();
        helper.succeedWhen(() -> {
            if (broken.get() == null) {
                try {
                    check.run();
                    return;
                } catch (GameTestAssertException e) {
                    throw e;
                } catch (RuntimeException e) {
                    System.getLogger("eris-test")
                            .log(System.Logger.Level.ERROR, "A GameTest check threw", e);
                    broken.set("The check threw " + e);
                }
            }
            helper.fail(broken.get());
        });
    }

    /** A chest with five diamonds, saved, so the chunk is not marked unsaved afterwards. */
    private static void chestChunk(GameTestHelper helper, ChunkPos pos) {
        ServerLevel level = helper.getLevel();
        level.getChunk(pos.x, pos.z);
        level.setBlock(cell(pos), Blocks.CHEST.defaultBlockState(), 2);
        ((ChestBlockEntity) level.getBlockEntity(cell(pos)))
                .setItem(0, new ItemStack(Items.DIAMOND, 5));
        level.getChunkSource().save(true);
    }

    private static int count(GameTestHelper helper, ChunkPos pos, Item item) {
        ServerLevel level = helper.getLevel();
        level.getChunk(pos.x, pos.z);
        return ((ChestBlockEntity) level.getBlockEntity(cell(pos))).countItem(item);
    }

    private static boolean gone(GameTestHelper helper, ChunkPos pos) {
        return !bridge(helper).mcWorlds().forLevel(helper.getLevel()).isChunkLoaded(pos.x, pos.z);
    }

    @GameTest(template = "empty", timeoutTicks = 400, batch = "eris_chunk_load")
    public static void aLoadComesLaterAndItsHandlerMayLoadTheNeighbour(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos pos = farChunk();
        ChunkPos next = new ChunkPos(pos.x + 1, pos.z);
        List<String> seen = new ArrayList<>();
        AtomicInteger first = new AtomicInteger(-1);
        AtomicInteger second = new AtomicInteger(-1);
        Subscription load =
                chunks(helper)
                        .load()
                        .subscribe(loaded -> {
                            if (same(loaded.chunk(), pos)) {
                                seen.add("load new=" + loaded.newChunk());
                                first.set(level.getServer().getTickCount());
                                level.getChunk(next.x, next.z);
                            } else if (same(loaded.chunk(), next)) {
                                second.set(level.getServer().getTickCount());
                            }
                        });
        level.getChunk(pos.x, pos.z);
        require(helper, seen.isEmpty(), "delivered from inside the load: " + seen);
        eventually(
                helper,
                () -> {
                    require(helper, second.get() >= 0, "waiting for the neighbour");
                    require(helper, seen.equals(List.of("load new=true")), "loads: " + seen);
                    require(helper, second.get() >= first.get(), "out of order");
                    load.close();
                });
    }

    @GameTest(template = "empty", timeoutTicks = 400, batch = "eris_chunk_dropped")
    public static void aChunkUnloadedBeforeItsDeliveryGivesNeitherEvent(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos pos = farChunk();
        List<String> seen = new ArrayList<>();
        Subscription load =
                chunks(helper)
                        .load()
                        .subscribe(loaded -> {
                            if (same(loaded.chunk(), pos)) {
                                seen.add("load");
                            }
                        });
        Subscription unload =
                chunks(helper)
                        .unload()
                        .subscribe(unloading -> {
                            if (same(unloading.chunk(), pos)) {
                                seen.add("unload");
                            }
                        });
        level.getChunkSource().addRegionTicket(HOLD, pos, 0, pos);
        level.getServer()
                .managedBlock(() -> level.getChunkSource().getChunkNow(pos.x, pos.z) != null);
        level.getChunkSource().removeRegionTicket(HOLD, pos, 0, pos);
        level.getChunkSource().save(true);
        require(helper, gone(helper, pos), "premise: the chunk was not unloaded at once");
        AtomicInteger after = new AtomicInteger();
        eventually(
                helper,
                () -> {
                    require(helper, after.incrementAndGet() > 10, "give it time");
                    require(helper, seen.isEmpty(), "events of a chunk nobody heard of: " + seen);
                    load.close();
                    unload.close();
                });
    }

    /**
     * Every unload reads the chest, writes it and loads the chunk, after making the game publish
     * its chunk map so that the unloading chunk would not be found. The items must be the same
     * after the next load, and the chunk must still go.
     */
    @GameTest(template = "empty", timeoutTicks = 600, batch = "eris_chunk_items")
    public static void unloadHandlersThatReadWriteAndLoadKeepTheItems(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        McWorld world = bridge(helper).mcWorlds().forLevel(level);
        ChunkPos pos = farChunk();
        chestChunk(helper, pos);
        List<String> seen = new ArrayList<>();
        Subscription unload =
                chunks(helper)
                        .unload()
                        .subscribe(unloading -> {
                            if (!same(unloading.chunk(), pos)) {
                                return;
                            }
                            ChunkPos other = farChunk();
                            level.getChunk(other.x, other.z);
                            ChestBlockEntity chest =
                                    (ChestBlockEntity) level.getBlockEntity(cell(pos));
                            int diamonds = chest.countItem(Items.DIAMOND);
                            boolean loaded = world.chunk(pos.x, pos.z, true).isPresent();
                            boolean has = level.getChunkSource().hasChunk(pos.x, pos.z);
                            chest.setItem(1, new ItemStack(Items.EMERALD, 1));
                            seen.add(diamonds + " " + loaded + " " + has);
                        });
        AtomicInteger after = new AtomicInteger();
        eventually(
                helper,
                () -> {
                    require(helper, !seen.isEmpty(), "waiting for the unload");
                    require(helper, after.incrementAndGet() > 40, "give a revival time to show");
                    require(helper, gone(helper, pos), "the chunk never unloads");
                    require(
                            helper,
                            seen.equals(List.of("5 true true")),
                            "unloads: " + seen.size() + " " + seen);
                    unload.close();
                    require(helper, count(helper, pos, Items.DIAMOND) == 5, "diamonds changed");
                    require(helper, count(helper, pos, Items.EMERALD) == 1, "the write was lost");
                });
    }

    @GameTest(template = "empty", timeoutTicks = 800, batch = "eris_chunk_neighbour")
    public static void anUnloadHandlerThatLoadsTheNeighbourKeepsTheItems(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos pos = farChunk();
        chestChunk(helper, pos);
        List<String> seen = new ArrayList<>();
        Subscription load =
                chunks(helper)
                        .load()
                        .subscribe(loaded -> {
                            if (same(loaded.chunk(), pos)) {
                                seen.add("load");
                            }
                        });
        Subscription unload =
                chunks(helper)
                        .unload()
                        .subscribe(unloading -> {
                            if (!same(unloading.chunk(), pos)) {
                                return;
                            }
                            seen.add("unload");
                            if (seen.size() == 1) {
                                level.getChunk(pos.x + 1, pos.z);
                            }
                        });
        AtomicInteger after = new AtomicInteger();
        eventually(
                helper,
                () -> {
                    require(helper, !seen.isEmpty(), "waiting for the unload");
                    require(helper, after.incrementAndGet() > 100, "give it time to go");
                    require(helper, gone(helper, pos), "the chunk never unloads: " + seen);
                    for (int i = 1; i < seen.size(); i++) {
                        require(
                                helper,
                                !seen.get(i).equals(seen.get(i - 1)),
                                "two events of a kind in a row: " + seen);
                    }
                    load.close();
                    unload.close();
                    require(helper, count(helper, pos, Items.DIAMOND) == 5, "diamonds changed");
                });
    }

    /** With no load listener, a handler that loads the neighbour every time cannot keep it. */
    @GameTest(template = "empty", timeoutTicks = 800, batch = "eris_chunk_unload_only")
    public static void anUnloadListenerAloneCannotKeepTheChunk(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos pos = farChunk();
        chestChunk(helper, pos);
        AtomicInteger asked = new AtomicInteger();
        Subscription unload =
                chunks(helper)
                        .unload()
                        .subscribe(unloading -> {
                            if (same(unloading.chunk(), pos)) {
                                asked.incrementAndGet();
                                level.getChunk(pos.x + 1, pos.z);
                            }
                        });
        AtomicInteger after = new AtomicInteger();
        eventually(
                helper,
                () -> {
                    require(helper, asked.get() > 0, "waiting for the unload");
                    require(helper, after.incrementAndGet() > 100, "give it time to go");
                    require(helper, gone(helper, pos), "the chunk never unloads: " + asked.get());
                    require(helper, asked.get() == 1, "unloads: " + asked.get());
                    unload.close();
                    require(helper, count(helper, pos, Items.DIAMOND) == 5, "diamonds changed");
                });
    }

    @GameTest(template = "empty", timeoutTicks = 600, batch = "eris_chunk_throw")
    public static void aThrowingUnloadHandlerStillSavesTheChunk(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos pos = farChunk();
        chestChunk(helper, pos);
        AtomicInteger asked = new AtomicInteger();
        Subscription unload =
                chunks(helper)
                        .unload()
                        .subscribe(unloading -> {
                            if (!same(unloading.chunk(), pos)) {
                                return;
                            }
                            asked.incrementAndGet();
                            ((ChestBlockEntity) level.getBlockEntity(cell(pos)))
                                    .setItem(1, new ItemStack(Items.EMERALD, 3));
                            throw new IllegalStateException("eris test: a broken handler");
                        });
        AtomicInteger after = new AtomicInteger();
        eventually(
                helper,
                () -> {
                    require(helper, asked.get() > 0, "waiting for the unload");
                    require(helper, after.incrementAndGet() > 20, "give the save time");
                    require(helper, gone(helper, pos), "the chunk never unloads");
                    unload.close();
                    require(helper, count(helper, pos, Items.EMERALD) == 3, "the write was lost");
                    require(helper, count(helper, pos, Items.DIAMOND) == 5, "diamonds changed");
                });
    }

    private static ArmorStand stand(GameTestHelper helper, ChunkPos pos) {
        ServerLevel level = helper.getLevel();
        level.setChunkForced(pos.x, pos.z, true);
        level.getChunk(pos.x, pos.z);
        ArmorStand stand = new ArmorStand(EntityType.ARMOR_STAND, level);
        stand.moveTo(cell(pos).getX() + 0.5, 90, cell(pos).getZ() + 0.5);
        stand.setNoGravity(true);
        require(helper, level.addFreshEntity(stand), "the stand was not added");
        return stand;
    }

    /**
     * Several chunks unload their entities while every handler loads another chunk, which changes
     * the set the game is walking. Then the entities are loaded again and announced.
     */
    @GameTest(template = "empty", timeoutTicks = 1200, batch = "eris_chunk_entities")
    public static void entitiesAreAnnouncedOnUnloadAndOnLoad(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<ChunkPos> positions = new ArrayList<>();
        List<UUID> stands = new ArrayList<>();
        ChunkPos base = farChunk();
        for (int i = 0; i < 4; i++) {
            ChunkPos pos = new ChunkPos(base.x + i * 40, base.z);
            positions.add(pos);
            stands.add(stand(helper, pos).getUUID());
        }
        List<UUID> unloaded = new ArrayList<>();
        List<UUID> loaded = new ArrayList<>();
        Consumer<dev.brms.eris.bridge.ChunkEntities> onUnload =
                event -> {
                    if (positions.stream().noneMatch(pos -> same(event.chunk(), pos))) {
                        return;
                    }
                    event.entities().forEach(e -> unloaded.add(e.uuid()));
                    ChunkPos other = farChunk();
                    level.getChunk(other.x, other.z);
                };
        Subscription unload = chunks(helper).entitiesUnload().subscribe(onUnload);
        Subscription load =
                chunks(helper)
                        .entitiesLoad()
                        .subscribe(event -> {
                            if (positions.stream().anyMatch(pos -> same(event.chunk(), pos))) {
                                event.entities().forEach(e -> loaded.add(e.uuid()));
                            }
                        });
        AtomicInteger phase = new AtomicInteger();
        eventually(
                helper,
                () -> {
                    if (phase.get() == 0) {
                        // An unload of entities never announced is silent, and ticks run faster
                        // than the
                        // disk answers: wait for the four loads first.
                        require(helper, loaded.containsAll(stands), "waiting for the first loads");
                        loaded.clear();
                        positions.forEach(p -> level.setChunkForced(p.x, p.z, false));
                        phase.set(1);
                    }
                    if (phase.get() == 1) {
                        require(
                                helper,
                                unloaded.size() >= 4,
                                "waiting for the entity unloads: "
                                        + unloaded.size()
                                        + " "
                                        + positions.stream()
                                                .map(p ->
                                                        level.areEntitiesLoaded(p.toLong())
                                                                + "/"
                                                                + (level.getChunkSource()
                                                                                .getChunkNow(
                                                                                        p.x, p.z)
                                                                        != null)
                                                                + "/"
                                                                + level.getForcedChunks()
                                                                        .contains(p.toLong()))
                                                .toList()
                                        + " present="
                                        + stands.stream()
                                                .map(id -> level.getEntity(id) != null)
                                                .toList());
                        require(
                                helper,
                                stands.stream().allMatch(id -> level.getEntity(id) == null),
                                "waiting for the stands to leave the world");
                        positions.forEach(p -> level.setChunkForced(p.x, p.z, true));
                        phase.set(2);
                    }
                    require(helper, loaded.size() >= 4, "waiting for the loads: " + loaded.size());
                    require(helper, unloaded.size() == 4, "unloads: " + unloaded.size());
                    require(helper, unloaded.containsAll(stands), "a stand was not announced");
                    require(helper, loaded.containsAll(stands), "a stand did not come back");
                    unload.close();
                    load.close();
                    positions.forEach(p -> level.setChunkForced(p.x, p.z, false));
                });
    }

    /**
     * A handler that only reads a block of its chunk loads it again, which brings the entities
     * back. Such a chunk must not be asked about every few ticks. No load listener: a load noted
     * and not yet delivered would make the next unload silent and hide the loop.
     */
    @GameTest(template = "empty", timeoutTicks = 1200, batch = "eris_chunk_entities_read")
    public static void anEntityUnloadHandlerThatReadsABlockIsNotAskedEveryTick(
            GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<ChunkPos> positions = new ArrayList<>();
        ChunkPos base = farChunk();
        for (int i = 0; i < 8; i++) {
            ChunkPos pos = new ChunkPos(base.x + i * 40, base.z);
            positions.add(pos);
            stand(helper, pos);
        }
        AtomicInteger asked = new AtomicInteger();
        AtomicReference<Subscription> unload = new AtomicReference<>();
        AtomicInteger ticks = new AtomicInteger();
        eventually(
                helper,
                () -> {
                    int tick = ticks.incrementAndGet();
                    if (tick == 60) {
                        unload.set(
                                chunks(helper)
                                        .entitiesUnload()
                                        .subscribe(event -> {
                                            for (ChunkPos pos : positions) {
                                                if (same(event.chunk(), pos)) {
                                                    asked.incrementAndGet();
                                                    level.getBlockState(cell(pos));
                                                }
                                            }
                                        }));
                        positions.forEach(p -> level.setChunkForced(p.x, p.z, false));
                    }
                    require(helper, tick > 260, "watching");
                    unload.get().close();
                    require(helper, asked.get() >= 8, "asked only " + asked.get());
                    require(helper, asked.get() <= 24, "asked " + asked.get() + " times");
                });
    }

    /** A double chest across a chunk border, read by the unload handler of both chunks. */
    @GameTest(template = "empty", timeoutTicks = 1200, batch = "eris_chunk_double_chest")
    public static void readingADoubleChestAcrossTheBorderDoesNotBounce(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos west = farChunk();
        ChunkPos east = new ChunkPos(west.x + 1, west.z);
        BlockPos left = new BlockPos(west.getMaxBlockX(), 80, west.getMinBlockZ() + 3);
        BlockPos right = left.east();
        level.getChunk(west.x, west.z);
        level.getChunk(east.x, east.z);
        var chest = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH);
        level.setBlock(left, chest.setValue(ChestBlock.TYPE, ChestType.LEFT), 2);
        level.setBlock(right, chest.setValue(ChestBlock.TYPE, ChestType.RIGHT), 2);
        ((ChestBlockEntity) level.getBlockEntity(left)).setItem(0, new ItemStack(Items.DIAMOND, 5));
        ((ChestBlockEntity) level.getBlockEntity(right))
                .setItem(0, new ItemStack(Items.EMERALD, 7));
        level.getChunkSource().save(true);
        AtomicInteger askedWest = new AtomicInteger();
        AtomicInteger askedEast = new AtomicInteger();
        Subscription unload =
                chunks(helper)
                        .unload()
                        .subscribe(event -> {
                            boolean isWest = same(event.chunk(), west);
                            if (!isWest && !same(event.chunk(), east)) {
                                return;
                            }
                            (isWest ? askedWest : askedEast).incrementAndGet();
                            BlockPos own = isWest ? left : right;
                            var state = level.getBlockState(own);
                            ChestBlock.getContainer(
                                            (ChestBlock) Blocks.CHEST, state, level, own, true)
                                    .countItem(Items.DIAMOND);
                        });
        AtomicInteger ticks = new AtomicInteger();
        eventually(
                helper,
                () -> {
                    require(helper, ticks.incrementAndGet() > 300, "watching");
                    unload.close();
                    int sum = askedWest.get() + askedEast.get();
                    require(helper, sum > 0, "never asked");
                    require(helper, sum <= 8, "asked " + askedWest + " and " + askedEast);
                    level.getChunk(west.x, west.z);
                    level.getChunk(east.x, east.z);
                    require(
                            helper,
                            ((ChestBlockEntity) level.getBlockEntity(left)).countItem(Items.DIAMOND)
                                    == 5,
                            "diamonds changed");
                    require(
                            helper,
                            ((ChestBlockEntity) level.getBlockEntity(right))
                                            .countItem(Items.EMERALD)
                                    == 7,
                            "emeralds changed");
                });
    }

    @GameTest(template = "empty", timeoutTicks = 1200, batch = "eris_chunk_flush_chest")
    public static void aFullSaveEndsWhenTheHandlerRevivesAChunkAboutToUnload(
            GameTestHelper helper) {
        flushAcrossTheBorder(helper, false);
    }

    /** The handler closes its subscription in the call, which switches the Mixins off. */
    @GameTest(template = "empty", timeoutTicks = 1200, batch = "eris_chunk_flush_once")
    public static void aFullSaveEndsWhenTheHandlerRevivesAChunkAndUnsubscribes(
            GameTestHelper helper) {
        flushAcrossTheBorder(helper, true);
    }

    /**
     * Two chunks with a double chest between them are released and fully saved in one tick. The
     * handler reads the chest, which revives the other chunk while its unload is queued, and claims
     * it as a generation task would, so the outcome does not depend on the workers. A save that
     * does not end is broken off by a watchdog; {@code timeoutTicks} cannot do that, as the server
     * thread never leaves the save.
     */
    private static void flushAcrossTheBorder(GameTestHelper helper, boolean once) {
        ServerLevel level = helper.getLevel();
        var chest = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH);
        AtomicInteger ticks = new AtomicInteger();
        AtomicInteger round = new AtomicInteger();
        AtomicReference<ChunkPos> west = new AtomicReference<>();
        eventually(
                helper,
                () -> {
                    int step = ticks.incrementAndGet();
                    if (step == 1) {
                        ChunkPos first = farChunk();
                        ChunkPos second = new ChunkPos(first.x + 1, first.z);
                        west.set(first);
                        for (ChunkPos pos : List.of(first, second)) {
                            level.setChunkForced(pos.x, pos.z, true);
                            level.getChunk(pos.x, pos.z);
                        }
                        BlockPos left = leftHalf(first);
                        level.setBlock(left, chest.setValue(ChestBlock.TYPE, ChestType.LEFT), 2);
                        level.setBlock(
                                left.east(), chest.setValue(ChestBlock.TYPE, ChestType.RIGHT), 2);
                        ((ChestBlockEntity) level.getBlockEntity(left))
                                .setItem(0, new ItemStack(Items.DIAMOND, 5));
                        ((ChestBlockEntity) level.getBlockEntity(left.east()))
                                .setItem(0, new ItemStack(Items.EMERALD, 7));
                    }
                    require(helper, step >= 30, "settling");
                    ChunkPos first = west.get();
                    ChunkPos second = new ChunkPos(first.x + 1, first.z);
                    BlockPos left = leftHalf(first);
                    if (step == 30) {
                        level.setChunkForced(first.x, first.z, false);
                        level.setChunkForced(second.x, second.z, false);
                        fullSaveWhileReading(helper, first, second, once);
                    }
                    require(
                            helper,
                            gone(helper, first) && gone(helper, second),
                            "waiting for the unload");
                    level.getChunk(first.x, first.z);
                    level.getChunk(second.x, second.z);
                    require(
                            helper,
                            ((ChestBlockEntity) level.getBlockEntity(left)).countItem(Items.DIAMOND)
                                    == 5,
                            "diamonds changed");
                    require(
                            helper,
                            ((ChestBlockEntity) level.getBlockEntity(left.east()))
                                            .countItem(Items.EMERALD)
                                    == 7,
                            "emeralds changed");
                    if (round.incrementAndGet() < 3) {
                        ticks.set(0);
                        require(helper, false, "next round");
                    }
                });
    }

    private static BlockPos leftHalf(ChunkPos west) {
        return new BlockPos(west.getMaxBlockX(), 80, west.getMinBlockZ() + 3);
    }

    private static void fullSaveWhileReading(
            GameTestHelper helper, ChunkPos west, ChunkPos east, boolean once) {
        ServerLevel level = helper.getLevel();
        var chunkMap = level.getChunkSource().chunkMap;
        Queue<Runnable> queue = unloadQueue(chunkMap);
        AtomicReference<ChunkHolder> claimed = new AtomicReference<>();
        AtomicReference<Subscription> subscription = new AtomicReference<>();
        subscription.set(
                chunks(helper)
                        .unload()
                        .subscribe(event -> {
                            boolean isWest = same(event.chunk(), west);
                            if (claimed.get() != null || !isWest && !same(event.chunk(), east)) {
                                return;
                            }
                            if (once) {
                                subscription.get().close();
                            }
                            BlockPos own = isWest ? leftHalf(west) : leftHalf(west).east();
                            ChestBlock.getContainer(
                                            (ChestBlock) Blocks.CHEST,
                                            level.getBlockState(own),
                                            level,
                                            own,
                                            true)
                                    .countItem(Items.DIAMOND);
                            ChunkPos other = isWest ? east : west;
                            ChunkHolder holder = chunkMap.getVisibleChunkIfPresent(other.toLong());
                            holder.increaseGenerationRefCount();
                            claimed.set(holder);
                        }));
        Runnable breakOff =
                () -> {
                    throw new SaveNeverEnded();
                };
        CountDownLatch saved = new CountDownLatch(1);
        Thread watchdog =
                new Thread(() -> {
                    try {
                        if (!saved.await(15, TimeUnit.SECONDS)) {
                            queue.add(breakOff);
                        }
                    } catch (InterruptedException ignored) {
                        // the test is over
                    }
                });
        watchdog.setDaemon(true);
        watchdog.start();
        boolean ended = true;
        try {
            level.save(null, true, false);
        } catch (SaveNeverEnded e) {
            ended = false;
            // What is left would spin in the next tick as well.
            queue.clear();
        } finally {
            saved.countDown();
            queue.remove(breakOff);
            subscription.get().close();
            ChunkHolder holder = claimed.get();
            if (holder != null) {
                holder.decreaseGenerationRefCount();
            }
        }
        // Not an assertion: succeedWhen would try again next tick.
        if (!ended || claimed.get() == null) {
            throw new IllegalStateException(
                    ended ? "the handler was never asked" : "the full save did not end");
        }
    }

    private static final class SaveNeverEnded extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }

    @SuppressWarnings("unchecked")
    private static Queue<Runnable> unloadQueue(ChunkMap chunkMap) {
        try {
            Field field = ChunkMap.class.getDeclaredField("unloadQueue");
            field.setAccessible(true);
            return (Queue<Runnable>) field.get(chunkMap);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @GameTest(template = "empty", timeoutTicks = 100, batch = "eris_chunk_prune")
    public static void thePastQuestionsArePrunedAtMostOncePerInterval(GameTestHelper helper) {
        AskedChunks<Integer> asked = new AskedChunks<>();
        AtomicInteger checked = new AtomicInteger();
        for (int i = 0; i < 40_000; i++) {
            asked.put((long) i, 0);
            asked.prune(
                    7,
                    tick -> {
                        checked.incrementAndGet();
                        return false;
                    });
        }
        require(
                helper,
                checked.get() == AskedChunks.PRUNE_SIZE,
                "one scan expected, entries checked: " + checked);
        asked.prune(7 + AskedChunks.PRUNE_INTERVAL_TICKS, tick -> true);
        require(helper, asked.isEmpty(), "expired entries stayed: " + asked.size());
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 600, batch = "eris_chunk_saveall")
    public static void aFullSaveWithAnEntityUnloadListenerEnds(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos pos = farChunk();
        stand(helper, pos);
        AtomicInteger asked = new AtomicInteger();
        Subscription unload =
                chunks(helper)
                        .entitiesUnload()
                        .subscribe(event -> {
                            // Once: a handler that always loads its chunk keeps it.
                            if (same(event.chunk(), pos) && asked.incrementAndGet() == 1) {
                                level.getChunk(pos.x, pos.z);
                                level.save(null, true, false);
                            }
                        });
        AtomicInteger waited = new AtomicInteger();
        eventually(
                helper,
                () -> {
                    if (waited.incrementAndGet() == 20) {
                        level.setChunkForced(pos.x, pos.z, false);
                    }
                    require(helper, waited.get() > 20, "let it settle");
                    level.save(null, true, false);
                    require(helper, asked.get() > 0, "waiting for the question");
                    require(
                            helper,
                            !level.areEntitiesLoaded(pos.toLong()),
                            "waiting for the entities to be stored and removed");
                    unload.close();
                });
    }

    @GameTest(template = "empty", timeoutTicks = 400, batch = "eris_chunk_player")
    public static void aChunkSentToAPlayerAndDroppedIsAnnounced(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos pos = farChunk();
        level.setChunkForced(pos.x, pos.z, true);
        ServerPlayer player = UnlistedPlayers.create(helper, UUID.randomUUID(), "eris-chunks");
        List<Boolean> seen = new ArrayList<>();
        Subscription subscription =
                chunks(helper)
                        .playerChunk()
                        .subscribe(event -> {
                            if (same(event.chunk(), pos)
                                    && event.player().uuid().equals(player.getUUID())) {
                                seen.add(event.sent());
                            }
                        });
        eventually(
                helper,
                () -> {
                    var chunk = level.getChunkSource().chunkMap.getChunkToSend(pos.toLong());
                    require(helper, chunk != null, "waiting for a chunk that can be sent");
                    // Never sent, so dropping it sends nothing and says nothing.
                    player.connection.chunkSender.markChunkPendingToSend(chunk);
                    player.connection.chunkSender.dropChunk(player, pos);
                    require(helper, seen.isEmpty(), "a chunk never sent was announced");
                    player.connection.chunkSender.markChunkPendingToSend(chunk);
                    player.connection.chunkSender.sendNextChunks(player);
                    player.connection.chunkSender.dropChunk(player, pos);
                    require(helper, seen.equals(List.of(true, false)), "events: " + seen);
                    subscription.close();
                    level.setChunkForced(pos.x, pos.z, false);
                });
    }

    @GameTest(template = "empty", timeoutTicks = 100, batch = "eris_chunk_idle")
    public static void withoutAListenerTheChunkMixinsAreOff(GameTestHelper helper) {
        require(helper, ChunkMixinSupport.handler() == null, "on without a listener");
        Subscription subscription = chunks(helper).unload().subscribe(event -> {});
        require(helper, ChunkMixinSupport.handler() != null, "off with a listener");
        subscription.close();
        require(helper, ChunkMixinSupport.handler() == null, "stayed on");
        helper.succeed();
    }
}
