// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BeaconToggle;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.WorldCreation;
import dev.brms.eris.bridge.WorldEnvironment;
import dev.brms.eris.bridge.WorldRequest;
import dev.brms.eris.mc1211.platform.ChunkMixinSupport;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import dev.brms.eris.mc1211.platform.world.RuntimeLevel;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * {@code BeaconDeactivatedEvent} of a chunk unload (ADR-071 track E6): what a handler reads, takes
 * and breaks in the departing chunk is the chunk that gets saved.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BeaconUnloadGameTests {

    private static final TicketType<ChunkPos> REVIVE =
            TicketType.create("eris_test_revive", Comparator.comparingLong(ChunkPos::toLong));

    private BeaconUnloadGameTests() {}

    /**
     * Only a beacon listener, in a world whose chunk map never had a chunk listener: a full save
     * ends although the handler revives the neighbour, whose unload is queued.
     */
    @GameTest(template = "empty", timeoutTicks = 400, batch = "eris_beacon_flush")
    public static void aFullSaveEndsWhenABeaconHandlerReadsTheNeighbour(GameTestHelper helper) {
        ServerLevel level = runtime(helper, "e6_flush");
        ChunkPos west = new ChunkPos(40, 40);
        ChunkPos east = new ChunkPos(41, 40);
        BlockPos left = at(west, 15, 3);
        BlockPos right = at(east, 0, 3);
        hold(level, west);
        hold(level, east);
        level.setBlock(left, Blocks.BEACON.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(right, Blocks.BEACON.defaultBlockState(), Block.UPDATE_CLIENTS);
        var chunkMap = level.getChunkSource().chunkMap;
        Queue<Runnable> queue = unloadQueue(chunkMap);
        AtomicReference<ChunkHolder> claimed = new AtomicReference<>();
        Runnable breakOff =
                () -> {
                    throw new SaveNeverEnded();
                };
        helper.startSequence()
                .thenIdle(20)
                .thenExecute(() -> {
                    require(helper, ChunkMixinSupport.handler() == null, "premise: a listener");
                    Subscription listening =
                            listen(
                                    helper,
                                    level,
                                    toggle -> {
                                        if (claimed.get() != null) {
                                            return;
                                        }
                                        boolean isWest = toggle.block().pos().x() == left.getX();
                                        level.getBlockState(isWest ? right : left);
                                        // As a generation task would, so the workers do not decide.
                                        ChunkHolder holder =
                                                chunkMap.getVisibleChunkIfPresent(
                                                        (isWest ? east : west).toLong());
                                        holder.increaseGenerationRefCount();
                                        claimed.set(holder);
                                    });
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
                    release(level, west);
                    release(level, east);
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
                        listening.close();
                        ChunkHolder holder = claimed.get();
                        if (holder != null) {
                            holder.decreaseGenerationRefCount();
                        }
                    }
                    discard(level);
                    require(helper, claimed.get() != null, "the handler was never asked");
                    require(helper, ended, "the full save did not end");
                })
                .thenSucceed();
    }

    /**
     * Items taken by the handler, directly and through the inventory a plugin holds, are gone after
     * the chunk is loaded again. Nothing else touches the chunk, which would save it by itself.
     */
    @GameTest(template = "empty", timeoutTicks = 600, batch = "eris_beacon_taken")
    public static void whatABeaconHandlerTakesStaysTaken(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos pos = far();
        BlockPos chest = at(pos, 3, 7);
        BlockPos bridged = at(pos, 7, 7);
        hold(level, pos);
        level.setBlock(at(pos, 3, 3), Blocks.BEACON.defaultBlockState(), Block.UPDATE_CLIENTS);
        chest(level, chest);
        chest(level, bridged);
        level.getChunkSource().save(true);
        McWorld world = bridge(helper).mcWorlds().forLevel(level);
        var empty = bridge(helper).itemCodec().snapshot(ItemStack.EMPTY);
        List<String> seen = new ArrayList<>();
        Subscription listening =
                listen(
                        helper,
                        level,
                        toggle -> {
                            if (toggle.block().pos().x() >> 4 != pos.x
                                    || toggle.block().pos().z() >> 4 != pos.z) {
                                return;
                            }
                            seen.add(toggle.kind().name());
                            ((ChestBlockEntity) level.getBlockEntity(chest)).removeItem(0, 5);
                            world.blockInventory(
                                            bridged.getX(), bridged.getY(), bridged.getZ(), false)
                                    .orElseThrow()
                                    .set(0, empty);
                        });
        release(level, pos);
        level.getChunkSource().save(true);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(!seen.isEmpty(), "told"))
                .thenWaitUntil(() -> helper.assertTrue(gone(level, pos), "unloaded"))
                .thenIdle(20)
                .thenExecute(() -> {
                    listening.close();
                    require(helper, seen.equals(List.of("OFF")), "told " + seen);
                    level.getChunk(pos.x, pos.z);
                    require(helper, diamonds(level, chest) == 0, "the chest kept its items");
                    require(helper, diamonds(level, bridged) == 0, "the inventory kept its items");
                })
                .thenSucceed();
    }

    /** The handler of one beacon breaks the other one and a block: each is told off once. */
    @GameTest(template = "empty", timeoutTicks = 600, batch = "eris_beacon_broken")
    public static void aBeaconHandlerThatBreaksTheOtherBeaconHearsItOnce(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos pos = far();
        BlockPos beacon = at(pos, 3, 3);
        BlockPos other = at(pos, 7, 3);
        BlockPos stone = at(pos, 11, 11);
        hold(level, pos);
        level.setBlock(beacon, Blocks.BEACON.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(other, Blocks.BEACON.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(stone, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.getChunkSource().save(true);
        List<Integer> seen = new ArrayList<>();
        Subscription listening =
                listen(
                        helper,
                        level,
                        toggle -> {
                            if (toggle.block().pos().x() >> 4 != pos.x
                                    || toggle.block().pos().z() >> 4 != pos.z) {
                                return;
                            }
                            seen.add(toggle.block().pos().x());
                            if (seen.size() == 1) {
                                boolean first = toggle.block().pos().x() == beacon.getX();
                                level.removeBlock(first ? other : beacon, false);
                                level.removeBlock(stone, false);
                            }
                        });
        release(level, pos);
        level.getChunkSource().save(true);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(!seen.isEmpty(), "told"))
                .thenWaitUntil(() -> helper.assertTrue(gone(level, pos), "unloaded"))
                .thenIdle(20)
                .thenExecute(() -> {
                    listening.close();
                    require(
                            helper,
                            seen.size() == 2 && !seen.get(0).equals(seen.get(1)),
                            "each beacon once: " + seen);
                    level.getChunk(pos.x, pos.z);
                    require(helper, level.getBlockState(stone).isAir(), "the stone is back");
                })
                .thenSucceed();
    }

    /**
     * A handler that asks for its own departing chunk, by ticket and by an asynchronous load, and
     * then loads another one: the chunk stays, nothing is read from the old file, and the beacon is
     * told on again.
     */
    @GameTest(template = "empty", timeoutTicks = 1200, batch = "eris_beacon_revived")
    public static void aChunkTakenBackByItsHandlerKeepsWhatItDid(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos pos = far();
        BlockPos beacon = at(pos, 7, 7).atY(100);
        BlockPos chest = at(pos, 12, 12).atY(100);
        level.setChunkForced(pos.x, pos.z, true);
        level.getChunk(pos.x, pos.z);
        for (BlockPos base :
                BlockPos.betweenClosed(beacon.offset(-1, -1, -1), beacon.offset(1, -1, 1))) {
            level.setBlock(base, Blocks.IRON_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        level.setBlock(beacon, Blocks.BEACON.defaultBlockState(), Block.UPDATE_CLIENTS);
        chest(level, chest);
        McWorld world = bridge(helper).mcWorlds().forLevel(level);
        List<BeaconToggle.Kind> seen = new ArrayList<>();
        boolean[] revive = {false};
        Subscription listening =
                listen(
                        helper,
                        level,
                        toggle -> {
                            if (toggle.block().pos().x() != beacon.getX()
                                    || toggle.block().pos().z() != beacon.getZ()) {
                                return;
                            }
                            seen.add(toggle.kind());
                            if (toggle.kind() == BeaconToggle.Kind.OFF && revive[0]) {
                                revive[0] = false;
                                level.getChunkSource().addRegionTicket(REVIVE, pos, 2, pos);
                                world.chunkAsync(pos.x, pos.z, true, false);
                                level.getChunk(pos.x + 20, pos.z);
                                ((ChestBlockEntity) level.getBlockEntity(chest)).removeItem(0, 5);
                            }
                        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(seen.contains(BeaconToggle.Kind.ON), "on"))
                .thenExecute(() -> {
                    level.getChunkSource().save(true);
                    seen.clear();
                    revive[0] = true;
                    level.setChunkForced(pos.x, pos.z, false);
                })
                .thenWaitUntil(() -> helper.assertTrue(seen.size() >= 2, "told " + seen))
                .thenExecute(() -> {
                    listening.close();
                    require(
                            helper,
                            seen.equals(List.of(BeaconToggle.Kind.OFF, BeaconToggle.Kind.ON)),
                            "seen " + seen);
                    require(helper, diamonds(level, chest) == 0, "the chest kept its items");
                    level.getChunkSource().removeRegionTicket(REVIVE, pos, 2, pos);
                })
                .thenWaitUntil(() -> helper.assertTrue(gone(level, pos), "unloaded"))
                .thenExecute(() -> {
                    level.getChunk(pos.x, pos.z);
                    require(helper, diamonds(level, chest) == 0, "the items came back");
                })
                .thenSucceed();
    }

    // ---- Helpers ----

    private static ChunkPos far() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return new ChunkPos(random.nextInt(2_000, 500_000), random.nextInt(2_000, 500_000));
    }

    private static BlockPos at(ChunkPos chunk, int x, int z) {
        return new BlockPos(chunk.getMinBlockX() + x, 80, chunk.getMinBlockZ() + z);
    }

    private static void hold(ServerLevel level, ChunkPos pos) {
        level.setChunkForced(pos.x, pos.z, true);
        level.getChunk(pos.x, pos.z);
    }

    private static void release(ServerLevel level, ChunkPos pos) {
        level.setChunkForced(pos.x, pos.z, false);
    }

    private static boolean gone(ServerLevel level, ChunkPos pos) {
        return level.getChunkSource().getChunkNow(pos.x, pos.z) == null;
    }

    private static void chest(ServerLevel level, BlockPos pos) {
        level.setBlock(pos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_CLIENTS);
        ((ChestBlockEntity) level.getBlockEntity(pos)).setItem(0, new ItemStack(Items.DIAMOND, 5));
    }

    private static int diamonds(ServerLevel level, BlockPos pos) {
        return ((ChestBlockEntity) level.getBlockEntity(pos)).countItem(Items.DIAMOND);
    }

    private static Subscription listen(
            GameTestHelper helper, ServerLevel level, Consumer<BeaconToggle> handler) {
        String key = level.dimension().location().toString();
        return bridge(helper)
                .blocks()
                .hooks()
                .beacon()
                .subscribe(toggle -> {
                    BlockRef block = toggle.block();
                    if (block.worldKey().equals(key)) {
                        handler.accept(toggle);
                    }
                });
    }

    /** A flat world of its own, with its own chunk map. */
    private static ServerLevel runtime(GameTestHelper helper, String name) {
        ErisGameBridge bridge = bridge(helper);
        Path container;
        try {
            container = Files.createTempDirectory("eris-beacon");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        WorldCreation answer =
                new ErisWorldLifecycle(
                                bridge.server(),
                                bridge.mcWorlds(),
                                bridge.worldHooksImpl(),
                                container,
                                () -> true)
                        .create(
                                new WorldRequest(
                                        name,
                                        "minecraft:" + name,
                                        WorldEnvironment.NORMAL,
                                        1L,
                                        WorldRequest.Terrain.FLAT,
                                        "",
                                        false,
                                        false,
                                        true));
        require(helper, answer instanceof WorldCreation.Ready, String.valueOf(answer));
        for (ServerLevel level : bridge.server().getAllLevels()) {
            if (level.dimension().location().getPath().equals(name)) {
                return level;
            }
        }
        throw new IllegalStateException("no level " + name);
    }

    private static void discard(ServerLevel level) {
        dev.brms.eris.mc1211.platform.world.RuntimeLevels.discard(
                level.getServer(), (RuntimeLevel) level, true);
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

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("no bridge");
        }
        return bridge;
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }
}
