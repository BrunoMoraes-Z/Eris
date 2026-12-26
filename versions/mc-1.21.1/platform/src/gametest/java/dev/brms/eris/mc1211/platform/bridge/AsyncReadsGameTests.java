// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import dev.brms.eris.mc1211.platform.PluginService;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of ADR-022 Amendment F: off-thread reads wait without a time limit and are released
 * when the server will serve no more of them. A test holds the server thread by sleeping on it.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AsyncReadsGameTests {

    private static final String OVERWORLD = "minecraft:overworld";

    private AsyncReadsGameTests() {}

    /** A wait past the warning mark is served all the same, and reported once for all readers. */
    @GameTest(template = "empty", timeoutTicks = 20000, batch = "eris_async_reads")
    public static void aReaderWaitsPastTheMarkAndIsServedAfterwards(GameTestHelper helper) {
        Recorded log = new Recorded();
        AsyncReads reads =
                new AsyncReads(
                        helper.getLevel().getServer(), log, () -> false, Duration.ofMillis(200));
        List<CompletableFuture<String>> readers = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            readers.add(offThread(() -> reads.hop(() -> "read")));
        }
        hold(1_500);
        boolean held = false;
        try {
            require(helper, readers.stream().noneMatch(CompletableFuture::isDone), "waiting");
            require(helper, log.lines.size() == 1, "one warning: " + log.lines);
            String warning = log.lines.peek();
            require(
                    helper,
                    warning.contains("still waiting")
                            && warning.contains("no tick has finished")
                            && warning.contains("\n\tat "),
                    warning);
            held = true;
        } finally {
            if (!held) {
                reads.close();
            }
        }
        eventually(
                helper,
                () -> {
                    hold(1);
                    require(helper, readers.stream().allMatch(CompletableFuture::isDone), "wait");
                    require(
                            helper,
                            readers.stream().allMatch(r -> r.join().equals("read")),
                            "served");
                    require(helper, log.lines.size() == 1, "still one warning: " + log.lines);
                    reads.close();
                });
    }

    /** The end of the server releases readers in the queue and readers waiting for a permit. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_async_reads")
    public static void theEndOfTheServerReleasesResultAndPermitWaiters(GameTestHelper helper) {
        AtomicBoolean ended = new AtomicBoolean();
        AsyncReads reads =
                new AsyncReads(
                        helper.getLevel().getServer(),
                        new Recorded(),
                        ended::get,
                        Duration.ofMinutes(1));
        // 64 hold a permit and sit in the queue, the others wait for one.
        List<CompletableFuture<String>> readers = new ArrayList<>();
        for (int i = 0; i < 70; i++) {
            readers.add(offThread(() -> reads.hopAsync(CompletableFuture::new, () -> "closed")));
        }
        hold(500);
        if (readers.stream().anyMatch(CompletableFuture::isDone)) {
            reads.close();
            helper.fail("premise: every reader waits");
        }
        ended.set(true);
        for (CompletableFuture<String> reader : readers) {
            require(helper, withoutTheServerThread(helper, reader).equals("closed"), "released");
        }
        String plain =
                withoutTheServerThread(
                        helper,
                        offThread(() -> {
                            try {
                                return reads.hop(() -> "served");
                            } catch (IllegalStateException e) {
                                return e.getMessage();
                            }
                        }));
        require(
                helper,
                plain.equals("Asynchronous block read aborted: the server is stopping"),
                plain);
        reads.close();
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 20000, batch = "eris_async_reads")
    public static void anInterruptDoesNotEndTheWait(GameTestHelper helper) {
        AsyncReads reads = reads(helper);
        AtomicReference<String> outcome = new AtomicReference<>();
        Thread reader =
                daemon(() -> {
                    try {
                        String read = reads.hop(() -> "read");
                        outcome.set(read + " " + Thread.currentThread().isInterrupted());
                    } catch (Throwable t) {
                        outcome.set(t.toString());
                    }
                });
        reader.start();
        hold(100);
        reader.interrupt();
        hold(600);
        require(helper, outcome.get() == null, "ended by the interrupt: " + outcome.get());
        eventually(
                helper,
                () -> {
                    hold(1);
                    require(helper, outcome.get() != null, "pending");
                    require(helper, outcome.get().equals("read true"), outcome.get());
                    reads.close();
                });
    }

    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_async_reads")
    public static void closingAnswersTheWaitingCallersAtOnce(GameTestHelper helper) {
        AsyncReads reads = reads(helper);
        // One waits in the queue, one for a load that never ends; then one comes too late.
        CompletableFuture<String> queued =
                offThread(() -> reads.hopAsync(CompletableFuture::new, () -> "closed"));
        hold(200);
        reads.close();
        require(
                helper,
                withoutTheServerThread(helper, queued).equals("closed"),
                "the waiting caller");
        require(
                helper,
                withoutTheServerThread(
                                helper,
                                offThread(() ->
                                        reads.hopAsync(
                                                () -> CompletableFuture.completedFuture("served"),
                                                () -> "closed")))
                        .equals("closed"),
                "a later caller");
        helper.succeed();
    }

    /** A request that waits for a load leaves its place in the queue's limit once served. */
    // Alone: it needs ticks that no other test slows down.
    @GameTest(template = "empty", timeoutTicks = 20000, batch = "eris_async_reads_slow")
    public static void slowLoadsDoNotKeepOtherReadsOut(GameTestHelper helper) {
        AsyncReads reads = reads(helper);
        AtomicInteger served = new AtomicInteger();
        List<CompletableFuture<String>> slow = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            slow.add(
                    offThread(() ->
                            reads.hopAsync(
                                    () -> {
                                        served.incrementAndGet();
                                        return new CompletableFuture<>();
                                    },
                                    () -> "closed")));
        }
        AtomicReference<CompletableFuture<String>> next = new AtomicReference<>();
        eventually(
                helper,
                () -> {
                    hold(1);
                    require(helper, served.get() == 64, "serving: " + served.get());
                    if (next.get() == null) {
                        next.set(offThread(() -> reads.hop(() -> "read")));
                    }
                    require(helper, next.get().isDone(), "pending");
                    require(helper, next.get().join().equals("read"), "served");
                    require(
                            helper,
                            slow.stream().noneMatch(CompletableFuture::isDone),
                            "still loading");
                    reads.close();
                });
    }

    /** A closed loader answers empty for everything it would have to wait for. */
    @GameTest(template = "empty", timeoutTicks = 20000, batch = "eris_async_reads")
    public static void aClosedChunkLoaderWaitsForNothing(GameTestHelper helper) {
        ChunkLoads loads = new ChunkLoads(bridge(helper));
        McWorld world = overworld(helper);
        ChunkPos loaded = farChunk();
        helper.getLevel().getChunk(loaded.x, loaded.z);
        helper.getLevel().setChunkForced(loaded.x, loaded.z, true);
        eventually(
                helper,
                () -> {
                    require(helper, published(helper, loaded), "publishing");
                    try {
                        ChunkPos far = farChunk();
                        CompletableFuture<Optional<ChunkBridge>> pending =
                                loads.load(world, far.x, far.z, true, false);
                        require(helper, !pending.isDone(), "premise: the load is pending");
                        loads.close();
                        require(
                                helper,
                                pending.isDone() && pending.getNow(null).isEmpty(),
                                "the pending load");
                        require(
                                helper,
                                message(pending::join).equals(AsyncReads.STOPPING),
                                "a joined abandoned load");
                        ChunkPos other = farChunk();
                        CompletableFuture<Optional<ChunkBridge>> later =
                                loads.load(world, other.x, other.z, true, false);
                        require(
                                helper,
                                later.isDone() && later.getNow(null).isEmpty(),
                                "a later load");
                        CompletableFuture<Optional<ChunkBridge>> held =
                                loads.load(world, loaded.x, loaded.z, false, false);
                        require(
                                helper,
                                held.isDone() && held.join().isPresent(),
                                "a loaded chunk on the server thread");
                        CompletableFuture<Optional<ChunkBridge>> off =
                                withoutTheServerThread(
                                        helper,
                                        offThread(() ->
                                                loads.load(
                                                        world, loaded.x, loaded.z, false, false)));
                        require(
                                helper,
                                off.isDone() && off.getNow(null).isEmpty(),
                                "off the server thread");
                    } finally {
                        loads.close();
                        helper.getLevel().setChunkForced(loaded.x, loaded.z, false);
                    }
                });
    }

    /** Loads asked while the loader closes are all answered, without a tick. */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_async_reads")
    public static void noLoadIsLeftPendingWhenAskedDuringTheClose(GameTestHelper helper) {
        ChunkLoads loads = new ChunkLoads(bridge(helper));
        McWorld world = overworld(helper);
        ChunkPos pos = farChunk();
        ConcurrentLinkedQueue<CompletableFuture<Optional<ChunkBridge>>> asked =
                new ConcurrentLinkedQueue<>();
        AtomicInteger count = new AtomicInteger();
        Thread submitter =
                daemon(() -> {
                    for (int i = 0; i < 2000; i++) {
                        asked.add(loads.load(world, pos.x, pos.z, false, false));
                        count.incrementAndGet();
                    }
                });
        submitter.start();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (count.get() < 100 && System.nanoTime() - deadline < 0) {
            Thread.onSpinWait();
        }
        loads.close();
        try {
            submitter.join(TimeUnit.SECONDS.toMillis(10));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        require(helper, !submitter.isAlive() && asked.size() == 2000, "submitted");
        require(helper, asked.stream().allMatch(CompletableFuture::isDone), "a load is pending");
        helper.succeed();
    }

    /**
     * A thread blocked on a load is released once the server ended, while the server thread still
     * runs the tick that would have to serve it.
     */
    @GameTest(template = "empty", timeoutTicks = 200, batch = "eris_async_reads")
    public static void aThreadBlockedOnALoadIsReleasedWhenTheServerEnds(GameTestHelper helper) {
        AtomicBoolean ended = new AtomicBoolean();
        ChunkLoads loads = new ChunkLoads(bridge(helper), ended::get);
        McWorld world = overworld(helper);
        ChunkPos far = farChunk();
        try {
            // As getChunkAt does: a stage derived from the load, joined or awaited with a timeout.
            CompletableFuture<String> joined =
                    offThread(() ->
                            message(() ->
                                    loads.load(world, far.x, far.z, true, false)
                                            .thenApply(Optional::isPresent)
                                            .join()));
            CompletableFuture<String> timed =
                    offThread(() ->
                            message(() ->
                                    loads.load(world, far.x, far.z, true, false)
                                            .get(1, TimeUnit.MINUTES)));
            hold(500);
            require(helper, !joined.isDone() && !timed.isDone(), "premise: both wait");
            ended.set(true);
            for (CompletableFuture<String> waiter : List.of(joined, timed)) {
                String message = withoutTheServerThread(helper, waiter);
                require(helper, message.equals(AsyncReads.STOPPING), message);
            }
            require(helper, ChunkLoads.ASYNC_LOADING.timeout() == 0, "a pending load expires");
        } finally {
            loads.close();
        }
        helper.succeed();
    }

    /** The message of the {@code IllegalStateException} the call ends with. */
    private static String message(Callable<?> call) {
        try {
            return "answered " + call.call();
        } catch (IllegalStateException e) {
            return e.getMessage();
        } catch (Exception e) {
            return e.toString();
        }
    }

    /** The lines an {@link AsyncReads} logs. */
    private static final class Recorded implements System.Logger {

        private final ConcurrentLinkedQueue<String> lines = new ConcurrentLinkedQueue<>();

        @Override
        public String getName() {
            return "eris-test";
        }

        @Override
        public boolean isLoggable(Level level) {
            return true;
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String message, Throwable thrown) {
            lines.add(message);
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String format, Object... params) {
            lines.add(format);
        }
    }

    private static AsyncReads reads(GameTestHelper helper) {
        return new AsyncReads(helper.getLevel().getServer(), System.getLogger("eris-test"));
    }

    private static ErisGameBridge bridge(GameTestHelper helper) {
        ErisGameBridge bridge = PluginService.bridge();
        if (bridge == null) {
            helper.fail("The plugin service has no live bridge");
        }
        return bridge;
    }

    private static McWorld overworld(GameTestHelper helper) {
        return (McWorld) bridge(helper).worlds().byKey(OVERWORLD).orElseThrow();
    }

    private static ChunkPos farChunk() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return new ChunkPos(random.nextInt(2_000, 500_000), random.nextInt(2_000, 500_000));
    }

    /** Whether the chunk's full-chunk future is done. */
    private static boolean published(GameTestHelper helper, ChunkPos pos) {
        var holder =
                helper.getLevel().getChunkSource().chunkMap.getVisibleChunkIfPresent(pos.toLong());
        return holder != null
                && holder.getFullChunkFuture().getNow(ChunkHolder.UNLOADED_LEVEL_CHUNK).isSuccess();
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    /** Keeps the server thread busy. */
    private static void hold(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static Thread daemon(Runnable task) {
        Thread thread = new Thread(task, "eris-async-reads-test");
        thread.setDaemon(true);
        return thread;
    }

    private static <T> CompletableFuture<T> offThread(Supplier<T> task) {
        return CompletableFuture.supplyAsync(task, runnable -> daemon(runnable).start());
    }

    /** Waits briefly without ticking: only a call that needs no server thread can finish. */
    private static <T> T withoutTheServerThread(GameTestHelper helper, CompletableFuture<T> call) {
        try {
            return call.get(3, TimeUnit.SECONDS);
        } catch (Exception e) {
            helper.fail("The call waited for the server thread or failed: " + e);
            return null;
        }
    }

    /**
     * {@code succeedWhen} for a check that may throw something else than the game's assertion,
     * which would take the whole server down: such a failure is kept and fails every later tick.
     */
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
}
