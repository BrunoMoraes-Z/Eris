// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import static dev.brms.eris.mc1211.platform.bridge.ChunkCaptureGameTests.eventually;
import static dev.brms.eris.mc1211.platform.bridge.ChunkCaptureGameTests.offThread;

import com.google.common.base.Suppliers;
import dev.brms.eris.mc1211.platform.ErisPlatform;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.ResourceBundle;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.ServerInterface;
import net.minecraft.server.dedicated.DedicatedServerProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * How long a read from another thread waits (ADR-022 Amendment F), with short limits on the tests'
 * own {@link AsyncReads}. Most of them hold the server thread on purpose, so each runs in its own
 * batch.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AsyncReadsGameTests {

    private AsyncReadsGameTests() {}

    @GameTest(template = "empty", timeoutTicks = 20000, batch = "eris_reads_join")
    public static void theServerThreadWaitingForAReaderIsReleasedOnce(GameTestHelper helper) {
        AsyncReads reads = reads(helper, new Recorder(), 2000, 500);
        long start = System.nanoTime();
        List<String> answers =
                held(
                        offThread(() -> {
                            List<String> five = new ArrayList<>();
                            for (int i = 0; i < 5; i++) {
                                five.add(attempt(() -> reads.hop(() -> "served")));
                            }
                            return five;
                        }));
        long millis = millisSince(start);
        require(
                helper,
                answers.equals(java.util.Collections.nCopies(5, AsyncReads.TIMED_OUT)),
                "answers " + answers);
        require(helper, millis >= 2000 && millis < 4000, "the five reads took " + millis + " ms");
        require(helper, reads.stalled(), "the stall is remembered");
        var server = helper.getLevel().getServer();
        int heldTick = server.getTickCount();
        AtomicReference<CompletableFuture<String>> later = new AtomicReference<>();
        eventually(
                helper,
                () -> {
                    LockSupport.parkNanos(1_000_000L);
                    // The count moves after the tick has ended, which is what ends the stall.
                    require(helper, server.getTickCount() > heldTick, "the held tick goes on");
                    if (later.get() == null) {
                        later.set(offThread(() -> reads.hop(() -> "served")));
                    }
                    require(helper, later.get().isDone(), "pending");
                    require(helper, later.get().join().equals("served"), "served after a tick");
                    reads.close();
                });
    }

    @GameTest(template = "empty", batch = "eris_reads_permits")
    public static void thePermitAndTheAnswerShareOneBound(GameTestHelper helper) {
        AsyncReads reads = reads(helper, new Recorder(), 4000, 200);
        List<CompletableFuture<String>> holders = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            holders.add(offThread(() -> attempt(() -> reads.hop(() -> "served"))));
        }
        sleep(2000);
        require(helper, holders.stream().noneMatch(CompletableFuture::isDone), "premise: waiting");
        AtomicReference<String> answer = new AtomicReference<>();
        long millis =
                held(
                        offThread(() -> {
                            long start = System.nanoTime();
                            answer.set(attempt(() -> reads.hop(() -> "served")));
                            return millisSince(start);
                        }));
        for (CompletableFuture<String> holder : holders) {
            require(helper, held(holder).equals(AsyncReads.TIMED_OUT), "a holder of a permit");
        }
        require(helper, AsyncReads.TIMED_OUT.equals(answer.get()), "answer " + answer.get());
        // Waiting for the permit and then a second bound would take about one and a half bounds.
        require(helper, millis >= 4000 && millis < 5000, "the 65th read took " + millis + " ms");
        reads.close();
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 20000, batch = "eris_reads_short")
    public static void aStallShorterThanTheBoundIsNotAnError(GameTestHelper helper) {
        Recorder log = new Recorder();
        AsyncReads reads = reads(helper, log, 20_000, 2000);
        CompletableFuture<String> install = offThread(() -> reads.hop(() -> "installed"));
        AtomicReference<CompletableFuture<String>> reader = new AtomicReference<>();
        eventually(
                helper,
                () -> {
                    LockSupport.parkNanos(1_000_000L);
                    require(helper, install.isDone(), "installing");
                    if (reader.get() == null) {
                        // Guava's frame is the first one that is neither Eris nor the JDK.
                        Supplier<String> plugin = Suppliers.memoize(() -> reads.hop(() -> "value"));
                        reader.set(offThread(plugin));
                        long start = System.nanoTime();
                        while (log.warnings.isEmpty() && millisSince(start) < 10_000) {
                            sleep(10);
                        }
                    }
                    require(helper, reader.get().isDone(), "pending");
                    require(helper, reader.get().join().equals("value"), "the value");
                    require(helper, log.warnings.size() == 1, "warnings " + log.warnings);
                    String line = log.warnings.get(0);
                    require(
                            helper,
                            line.contains(" at com.google.common.base.Suppliers")
                                    && line.contains("has not finished a tick")
                                    && line.contains("at most one such line per minute"),
                            line);
                    reads.close();
                });
    }

    @GameTest(template = "empty", timeoutTicks = 20000, batch = "eris_reads_once")
    public static void aStallLogsOneWarningForAllReaders(GameTestHelper helper) {
        Recorder log = new Recorder();
        AsyncReads reads = reads(helper, log, 20_000, 500);
        List<CompletableFuture<String>> readers = new ArrayList<>();
        AtomicInteger stalls = new AtomicInteger();
        eventually(
                helper,
                () -> {
                    LockSupport.parkNanos(1_000_000L);
                    require(
                            helper,
                            readers.stream().allMatch(CompletableFuture::isDone),
                            "pending");
                    if (stalls.get() < 2) {
                        stalls.incrementAndGet();
                        for (int i = 0; i < 20; i++) {
                            readers.add(offThread(() -> reads.hop(() -> "value")));
                        }
                        sleep(2000);
                        helper.fail("stalled");
                    }
                    require(
                            helper,
                            readers.stream().allMatch(reader -> reader.join().equals("value")),
                            "values");
                    require(helper, log.warnings.size() == 1, "warnings " + log.warnings);
                    reads.close();
                });
    }

    @GameTest(template = "empty", timeoutTicks = 20000, batch = "eris_reads_load")
    public static void aSlowLoadDoesNotFailOtherReads(GameTestHelper helper) {
        AsyncReads reads = reads(helper, new Recorder(), 3000, 1500);
        AtomicReference<Boolean> stalledAfterTheFirst = new AtomicReference<>();
        // One thread, so that the second read starts right after the first gave up.
        CompletableFuture<List<String>> both =
                offThread(() -> {
                    String first =
                            attempt(() ->
                                    reads.hopAsync(
                                            () -> new CompletableFuture<String>(), () -> "closed"));
                    stalledAfterTheFirst.set(reads.stalled());
                    return List.of(first, attempt(() -> reads.hop(() -> "served")));
                });
        eventually(
                helper,
                () -> {
                    LockSupport.parkNanos(1_000_000L);
                    require(helper, both.isDone(), "pending");
                    require(helper, !stalledAfterTheFirst.get(), "a server that ticks is no stall");
                    require(
                            helper,
                            both.join().equals(List.of(AsyncReads.TIMED_OUT, "served")),
                            "answers " + both.join());
                    reads.close();
                });
    }

    @GameTest(template = "empty", batch = "eris_reads_nowarn")
    public static void noWarningWhenTheBoundIsTheWarningMark(GameTestHelper helper) {
        Recorder log = new Recorder();
        AsyncReads reads = reads(helper, log, 200, 200);
        String answer = held(offThread(() -> attempt(() -> reads.hop(() -> "served"))));
        require(helper, answer.equals(AsyncReads.TIMED_OUT), "answer " + answer);
        require(helper, log.warnings.isEmpty(), "warnings " + log.warnings);
        reads.close();
        helper.succeed();
    }

    /** A reader that gives up just as a tick ends must not leave the stall behind. */
    @GameTest(template = "empty", timeoutTicks = 20000, batch = "eris_reads_race")
    public static void aGiveUpThatRacedATickIsNotAStall(GameTestHelper helper) {
        AsyncReads reads = reads(helper, new Recorder(), 30_000, 5000);
        long warn = TimeUnit.MILLISECONDS.toNanos(5000);
        CompletableFuture<String> install = offThread(() -> reads.hop(() -> "installed"));
        AtomicReference<Long> seen = new AtomicReference<>();
        eventually(
                helper,
                () -> {
                    LockSupport.parkNanos(1_000_000L);
                    require(helper, install.isDone(), "installing");
                    if (seen.get() == null) {
                        seen.set(reads.lastTick());
                    }
                    require(helper, reads.lastTick() != seen.get(), "waiting for a tick");
                    reads.noteGiveUp(seen.get(), seen.get() + warn);
                    require(helper, !reads.stalled(), "a tick ended since the reader looked");
                    long now = reads.lastTick();
                    reads.noteGiveUp(now, now + warn - 1);
                    require(helper, !reads.stalled(), "short of the mark");
                    reads.noteGiveUp(now, now + warn);
                    require(helper, reads.stalled(), "no tick since");
                    reads.close();
                });
    }

    @GameTest(template = "empty", batch = "eris_reads_wiring")
    public static void theBoundComesFromMaxTickTime(GameTestHelper helper) {
        var settings = new Properties();
        settings.setProperty("max-tick-time", "20000");
        var properties = new DedicatedServerProperties(settings);
        ServerInterface dedicated =
                (ServerInterface)
                        Proxy.newProxyInstance(
                                ServerInterface.class.getClassLoader(),
                                new Class<?>[] {ServerInterface.class},
                                (proxy, method, args) ->
                                        method.getName().equals("getProperties")
                                                ? properties
                                                : null);
        require(
                helper,
                AsyncReads.limitsOf(dedicated).equals(ReadLimits.of(20_000)),
                "a dedicated server: " + AsyncReads.limitsOf(dedicated));
        require(
                helper,
                AsyncReads.limitsOf(helper.getLevel().getServer()).equals(ReadLimits.of(0)),
                "a server without a watchdog");
        helper.succeed();
    }

    /** What the helper of the tests with real limits accepts as a stall, and what it does not. */
    @GameTest(template = "empty", timeoutTicks = 20000, batch = "eris_reads_excuse")
    public static void onlyAStallThatNoReadCausedIsExcused(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        Thread serverThread = Thread.currentThread();
        var timeout = new CompletionException(new IllegalStateException(AsyncReads.TIMED_OUT));
        int now = server.getTickCount();
        AtomicInteger retries = new AtomicInteger();
        require(helper, ServerStalls.excuse(timeout, server, now - 2, 2, retries), "two ticks");
        require(helper, !ServerStalls.excuse(timeout, server, now - 3, 2, retries), "three ticks");
        require(
                helper,
                !ServerStalls.excuse(new IllegalStateException("other"), server, now, 2, retries),
                "another failure");
        require(helper, ServerStalls.excuse(timeout, server, now, 2, retries), "second retry");
        require(helper, !ServerStalls.excuse(timeout, server, now, 2, retries), "third retry");
        require(helper, !ServerStalls.servingARead(serverThread), "no read is being served");

        AsyncReads reads = reads(helper, new Recorder(), 30_000, 5000);
        CompletableFuture<Boolean> inside =
                offThread(() -> reads.hop(() -> ServerStalls.servingARead(serverThread)));
        eventually(
                helper,
                () -> {
                    LockSupport.parkNanos(1_000_000L);
                    require(helper, inside.isDone(), "pending");
                    require(helper, inside.join(), "a read is being served");
                    reads.close();
                });
    }

    /** Reads with short limits on which a read has given up during a stall of this thread. */
    static AsyncReads stalledReads(GameTestHelper helper) {
        AsyncReads reads = reads(helper, new Recorder(), 1000, 200);
        String first = held(offThread(() -> attempt(() -> reads.hop(() -> "served"))));
        String second = held(offThread(() -> attempt(() -> reads.hop(() -> "served"))));
        require(
                helper,
                first.equals(AsyncReads.TIMED_OUT)
                        && reads.stalled()
                        && second.equals(AsyncReads.TIMED_OUT),
                "premise: stalled");
        return reads;
    }

    private static AsyncReads reads(
            GameTestHelper helper, Recorder log, long boundMillis, long warnMillis) {
        return new AsyncReads(
                helper.getLevel().getServer(),
                log,
                new ReadLimits(
                        TimeUnit.MILLISECONDS.toNanos(boundMillis),
                        TimeUnit.MILLISECONDS.toNanos(warnMillis)));
    }

    /** The answer of a read, or the message of the exception it gave. */
    private static String attempt(Supplier<String> read) {
        try {
            return read.get();
        } catch (IllegalStateException e) {
            return e.getMessage();
        }
    }

    /** Waits for another thread while this server thread stands still. */
    private static <T> T held(CompletableFuture<T> call) {
        try {
            return call.get(20, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException("the call did not return", e);
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static long millisSince(long nanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - nanos);
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        helper.assertTrue(condition, message);
    }

    private static final class Recorder implements System.Logger {

        private final List<String> warnings = new CopyOnWriteArrayList<>();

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
            warnings.add(message);
        }

        @Override
        public void log(Level level, ResourceBundle bundle, String format, Object... params) {
            warnings.add(format);
        }
    }
}
