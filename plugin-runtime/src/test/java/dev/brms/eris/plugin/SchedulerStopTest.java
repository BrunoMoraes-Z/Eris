// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import dev.brms.eris.plugin.boundary.FailureBoundary;
import dev.brms.eris.plugin.scheduler.DetachedTask;
import dev.brms.eris.plugin.scheduler.Scheduler;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.ResourceBundle;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The async pool when the server stops or a plugin is disabled (ADR-009 Amendment C): growth in
 * steps, refused threads, and tasks that never start.
 */
class SchedulerStopTest {

    private static final int THREADS = 2;

    private final List<String> log = Collections.synchronizedList(new ArrayList<>());
    private final System.Logger logger = recording(log);
    private final ManualTicks ticks = new ManualTicks();
    private final Scheduler scheduler = new Scheduler(ticks, THREADS, 4096, logger);
    private final FailureBoundary owner = FailureBoundary.withDefaults("P", logger, b -> {});
    private final FailureBoundary other = FailureBoundary.withDefaults("Q", logger, b -> {});
    private final CountDownLatch release = new CountDownLatch(1);
    private final AtomicInteger ran = new AtomicInteger();

    @AfterEach
    void close() {
        release.countDown();
        scheduler.shutdown(Duration.ofSeconds(5));
    }

    @Test
    void aFullQueueOfShortTasksDrainsWithFarFewerThreadsThanTasks() throws Exception {
        CountDownLatch held = new CountDownLatch(1);
        submit(owner, THREADS, () -> await(held));
        submit(owner, 4096, ran::incrementAndGet);
        assertThat(pool().getQueue()).hasSize(4096);
        held.countDown();

        stopStep();

        assertThat(pool().getQueue()).isEmpty();
        assertThat(scheduler.shutdown(Duration.ofSeconds(10))).isEmpty();
        assertThat(ran.get()).isEqualTo(4096);
        assertThat(pool().getLargestPoolSize()).isLessThan(512);
    }

    @Test
    void moreBlockedTasksThanThreadsWaitingOnOneInTheQueueAllFinish() {
        CountDownLatch signal = new CountDownLatch(1);
        submit(
                owner,
                40,
                () -> {
                    await(signal);
                    ran.incrementAndGet();
                });
        submit(owner, 1, signal::countDown);

        stopStep();

        assertThat(scheduler.shutdown(Duration.ofSeconds(10))).isEmpty();
        assertThat(ran.get()).isEqualTo(40);
    }

    @Test
    void nothingWaitingAddsNoThread() throws Exception {
        stopStep();

        assertThat(pool().getPoolSize()).isZero();
        assertThat(pool().getCorePoolSize()).isEqualTo(THREADS);
    }

    @Test
    void aRefusedThreadNeverEscapesAndTheQueueDrainsOnTheThreadsThereAre() throws Exception {
        failAfter(6);
        submit(owner, 40, this::awaitReleaseAndCount);

        stopStep();

        assertThat(pool().getPoolSize()).isEqualTo(6);
        assertThat(pool().getCorePoolSize()).isEqualTo(6);
        assertThat(pool().getMaximumPoolSize()).isEqualTo(6);
        assertThat(log)
                .filteredOn(l -> l.contains("Could not start another async thread"))
                .hasSize(1);
        release.countDown();
        assertThat(scheduler.shutdown(Duration.ofSeconds(10))).isEmpty();
        assertThat(ran.get()).isEqualTo(40);
        assertThat(log)
                .filteredOn(l -> l.contains("Could not start another async thread"))
                .hasSize(1);
    }

    @Test
    void tasksThatNeverStartAreCountedPerPluginAndDoNotRunLater() throws Exception {
        failAfter(THREADS);
        submit(owner, THREADS, this::awaitReleaseAndCount);
        submit(owner, 5, ran::incrementAndGet);
        submit(other, 3, ran::incrementAndGet);

        stopStep();
        assertThat(scheduler.shutdown(Duration.ofMillis(200))).containsExactly(owner, owner);

        assertThat(log)
                .anyMatch(l -> l.contains("5 async task(s) of plugin P did not run"))
                .anyMatch(l -> l.contains("3 async task(s) of plugin Q did not run"));
        release.countDown();
        Thread.sleep(200);
        assertThat(ran.get()).isEqualTo(THREADS);
    }

    @Test
    void theStepEndsAtTheLimitWhenThreadsAreSlowToStart() throws Exception {
        ThreadFactory real = pool().getThreadFactory();
        pool().setThreadFactory(runnable -> {
            pause(200);
            return real.newThread(runnable);
        });
        submit(owner, 600, this::awaitReleaseAndCount);

        long start = System.nanoTime();
        stopStep();
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        // At 200 ms a thread only about a dozen fit in the limit; load can only lower that. One
        // resize for the doubling from 8 would start all 16 before looking at the clock.
        assertThat(pool().getPoolSize()).isLessThan(16);
        assertThat(millis).isBetween(1_900L, 10_000L);
        assertThat(pool().getQueue()).isNotEmpty();
        release.countDown();
    }

    @Test
    void anErrorFromExecuteDoesNotEscapeAndLeaksNoRegistration() throws Exception {
        failAfter(0);

        assertThatCode(
                        () -> {
                            scheduler.runTaskAsync(owner, ran::incrementAndGet);
                            scheduler.runTaskLaterAsync(owner, 1, ran::incrementAndGet);
                            ticks.tick(1);
                        })
                .doesNotThrowAnyException();

        long start = System.nanoTime();
        assertThat(scheduler.shutdown(Duration.ofSeconds(10))).isEmpty();
        // A leaked registration would make the wait last its ten seconds.
        assertThat(System.nanoTime() - start).isLessThan(TimeUnit.SECONDS.toNanos(5));
        assertThat(log).filteredOn(l -> l.contains("No thread for async task")).hasSize(2);
    }

    @Test
    void aTaskWhoseThreadIsRefusedInsideExecuteWaitsForTheThreadsThereAre() throws Exception {
        CountDownLatch held = new CountDownLatch(1);
        submit(owner, 1, () -> await(held));
        failAfter(0);

        assertThatCode(() -> submit(owner, 1, ran::incrementAndGet)).doesNotThrowAnyException();
        held.countDown();

        assertThat(scheduler.shutdown(Duration.ofSeconds(10))).isEmpty();
        assertThat(ran.get()).isEqualTo(1);
    }

    @Test
    void disablingAPluginStartsItsTasksAndRestoresThePoolSize() throws Exception {
        submit(owner, THREADS, this::awaitReleaseAndCount);
        submit(owner, 30, this::awaitReleaseAndCount);

        disableStep();
        assertThat(pool().getQueue()).isEmpty();
        owner.retire();
        assertThat(scheduler.releaseAsync(owner)).isTrue();

        assertThat(pool().getCorePoolSize()).isEqualTo(THREADS);
        assertThat(pool().getMaximumPoolSize()).isEqualTo(THREADS);
        release.countDown();
        assertThat(scheduler.shutdown(Duration.ofSeconds(10))).isEmpty();
        assertThat(ran.get()).isEqualTo(THREADS + 30);
    }

    @Test
    void tasksOfADisabledPluginThatGetNoThreadAreWithdrawnAndCounted() throws Exception {
        failAfter(THREADS);
        submit(other, THREADS, this::awaitReleaseAndCount);
        submit(owner, 4, ran::incrementAndGet);

        disableStep();
        assertThat(scheduler.releaseAsync(owner)).isTrue();

        assertThat(pool().getQueue()).isEmpty();
        assertThat(log)
                .filteredOn(l -> l.contains("4 async task(s) of plugin P did not run"))
                .hasSize(1);
        release.countDown();
        assertThat(scheduler.shutdown(Duration.ofSeconds(10))).isEmpty();
        assertThat(ran.get()).isEqualTo(THREADS);
    }

    @Test
    void whileStoppingAQueuedTaskKeepsItsPluginsLoaderOpen() throws Exception {
        failAfter(THREADS);
        submit(owner, THREADS, this::awaitReleaseAndCount);
        submit(owner, 4, ran::incrementAndGet);
        stopStep();

        assertThat(scheduler.releaseAsync(owner)).isFalse();
        assertThat(scheduler.releaseAsync(other)).isTrue();

        release.countDown();
        assertThat(scheduler.shutdown(Duration.ofSeconds(10))).isEmpty();
        assertThat(ran.get()).isEqualTo(THREADS + 4);
    }

    @Test
    void tasksDroppedByATrippedBoundaryAtStopAreCounted() {
        CountDownLatch started = new CountDownLatch(THREADS);
        submit(
                owner,
                THREADS,
                () -> {
                    started.countDown();
                    awaitReleaseAndCount();
                });
        await(started);
        submit(owner, 5, ran::incrementAndGet);
        for (int i = 0; i < FailureBoundary.DEFAULT_THRESHOLD; i++) {
            owner.run(() -> {
                throw new IllegalStateException("trip");
            });
        }

        stopStep();
        release.countDown();
        assertThat(scheduler.shutdown(Duration.ofSeconds(10))).isEmpty();

        assertThat(log)
                .anyMatch(l ->
                        l.contains("5 async task(s) of plugin P did not run")
                                && l.contains("5 dropped because"));
        assertThat(ran.get()).isEqualTo(THREADS);
    }

    @Test
    void anInterruptDoesNotCutTheWaitShort() {
        submit(
                owner,
                1,
                () -> {
                    pause(500);
                    ran.incrementAndGet();
                });
        Thread.currentThread().interrupt();

        assertThat(scheduler.shutdown(Duration.ofSeconds(10))).isEmpty();

        assertThat(Thread.interrupted()).isTrue();
        assertThat(ran.get()).isEqualTo(1);
    }

    @Test
    void aRunningDetachedTaskCountsAsStillRunning() {
        CountDownLatch started = new CountDownLatch(1);
        scheduler.runTaskAsync(
                owner,
                (DetachedTask)
                        () -> {
                            started.countDown();
                            await(release);
                        });
        await(started);

        assertThat(scheduler.shutdown(Duration.ofSeconds(10))).isEmpty();

        assertThat(scheduler.asyncTasksRunning()).isTrue();
    }

    // An Error that escapes a step must fail the test by name: JUnit rethrows an OutOfMemoryError,
    // which ends the whole test process.
    private void stopStep() {
        assertThatCode(() -> scheduler.startQueuedAsync()).doesNotThrowAnyException();
    }

    private void disableStep() {
        assertThatCode(() -> scheduler.startQueuedAsync(owner)).doesNotThrowAnyException();
    }

    @Test
    void afterARefusedThreadTheThreadsThereAreGoOnDrainingWithinTheLimit() throws Exception {
        failAfter(THREADS);
        submit(owner, THREADS, this::awaitReleaseAndCount);
        submit(owner, 4, ran::incrementAndGet);
        new Thread(
                        () -> {
                            pause(500);
                            release.countDown();
                        })
                .start();

        disableStep();

        assertThat(pool().getQueue()).isEmpty();
        assertThat(scheduler.releaseAsync(owner)).isTrue();
        assertThat(log).noneMatch(l -> l.contains("did not run"));
        assertThat(scheduler.shutdown(Duration.ofSeconds(10))).isEmpty();
        assertThat(ran.get()).isEqualTo(THREADS + 4);
    }

    @Test
    void aTaskQueuedTwiceRunsOnce() throws Exception {
        CountDownLatch held = new CountDownLatch(1);
        submit(owner, THREADS, () -> await(held));
        submit(owner, 1, ran::incrementAndGet);
        // What a submit whose thread was refused does when a thread took the task meanwhile.
        Runnable queued = pool().getQueue().peek();
        pool().getQueue().add(queued);
        held.countDown();

        long start = System.nanoTime();
        assertThat(scheduler.shutdown(Duration.ofSeconds(10))).isEmpty();

        assertThat(System.nanoTime() - start).isLessThan(TimeUnit.SECONDS.toNanos(5));
        assertThat(pool().awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        assertThat(ran.get()).isEqualTo(1);
    }

    private void submit(FailureBoundary boundary, int count, Runnable body) {
        for (int i = 0; i < count; i++) {
            scheduler.runTaskAsync(boundary, body);
        }
    }

    private void awaitReleaseAndCount() {
        await(release);
        ran.incrementAndGet();
    }

    /** The pool refuses every thread after it has {@code count}, as a process limit does. */
    private void failAfter(int count) throws Exception {
        ThreadFactory real = pool().getThreadFactory();
        AtomicInteger made = new AtomicInteger(pool().getPoolSize());
        pool().setThreadFactory(runnable -> {
            if (made.incrementAndGet() > count) {
                throw new OutOfMemoryError("unable to create native thread (simulated)");
            }
            return real.newThread(runnable);
        });
    }

    private ThreadPoolExecutor pool() throws Exception {
        var field = Scheduler.class.getDeclaredField("async");
        field.setAccessible(true);
        return (ThreadPoolExecutor) field.get(scheduler);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    static System.Logger recording(List<String> log) {
        return new System.Logger() {
            @Override
            public String getName() {
                return "recording";
            }

            @Override
            public boolean isLoggable(Level level) {
                return true;
            }

            @Override
            public void log(Level level, ResourceBundle bundle, String message, Throwable thrown) {
                log.add(level + " " + message);
            }

            @Override
            public void log(Level level, ResourceBundle bundle, String message, Object... params) {
                log.add(level + " " + message);
            }
        };
    }
}
