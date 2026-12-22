// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.boundary.FailureBoundary;
import dev.brms.eris.plugin.scheduler.DetachedTask;
import dev.brms.eris.plugin.scheduler.ScheduledTask;
import dev.brms.eris.plugin.scheduler.Scheduler;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class SchedulerTest {

    private final ManualTicks ticks = new ManualTicks();
    private final Scheduler scheduler = new Scheduler(ticks, 2, 16, System.getLogger("test"));
    private final FailureBoundary owner =
            FailureBoundary.withDefaults("P", System.getLogger("test"), b -> {});

    @AfterEach
    void close() {
        scheduler.close();
    }

    @Test
    void taskRunsOnTheNextTickNotImmediately() {
        List<Long> ran = new ArrayList<>();
        scheduler.runTask(owner, () -> ran.add(ticks.currentTick()));

        assertThat(ran).isEmpty();
        ticks.tick(1);
        assertThat(ran).containsExactly(1L);
        ticks.tick(5);
        assertThat(ran).hasSize(1);
    }

    @Test
    void delayedAndRepeatingTasksFollowBukkitTiming() {
        List<Long> once = new ArrayList<>();
        List<Long> repeat = new ArrayList<>();
        scheduler.runTaskLater(owner, 3, () -> once.add(ticks.currentTick()));
        scheduler.runTaskTimer(owner, 2, 2, () -> repeat.add(ticks.currentTick()));

        ticks.tick(8);

        assertThat(once).containsExactly(3L);
        assertThat(repeat).containsExactly(2L, 4L, 6L, 8L);
    }

    @Test
    void cancelledTasksDoNotRun() {
        List<String> ran = new ArrayList<>();
        ScheduledTask task = scheduler.runTaskTimer(owner, 1, 1, () -> ran.add("x"));
        ticks.tick(2);
        task.cancel();
        ticks.tick(3);

        assertThat(ran).hasSize(2);
    }

    @Test
    void cancelAllDropsAnOwnersTasks() {
        FailureBoundary other = FailureBoundary.withDefaults("Q", System.getLogger("t"), b -> {});
        List<String> ran = new ArrayList<>();
        scheduler.runTaskLater(owner, 1, () -> ran.add("mine"));
        scheduler.runTaskLater(other, 1, () -> ran.add("theirs"));

        scheduler.cancelAll(owner);
        ticks.tick(2);

        assertThat(ran).containsExactly("theirs");
    }

    @Test
    void throwingTaskIsContainedAndLaterTasksStillRun() {
        List<String> ran = new ArrayList<>();
        scheduler.runTask(
                owner,
                () -> {
                    throw new IllegalStateException("boom");
                });
        scheduler.runTask(owner, () -> ran.add("ok"));

        ticks.tick(1);

        assertThat(ran).containsExactly("ok");
        assertThat(owner.stats().failures()).isEqualTo(1);
    }

    @Test
    void asyncTasksRunOffTheMainThread() throws Exception {
        AtomicReference<Thread> thread = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(2);
        scheduler.runTaskAsync(
                owner,
                () -> {
                    thread.set(Thread.currentThread());
                    done.countDown();
                });
        scheduler.runTaskLaterAsync(owner, 2, done::countDown);
        ticks.tick(2);

        assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(thread.get()).isNotSameAs(Thread.currentThread());
        assertThat(thread.get().getName()).startsWith("Eris Async Scheduler #");
        assertThat(thread.get().isVirtual()).isFalse();
    }

    @Test
    void asyncTasksRunThroughTheFailureBoundary() throws Exception {
        ClassLoader layer = new ClassLoader("layer", null) {};
        owner.contextLoader(layer);
        AtomicReference<ClassLoader> seen = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(2);
        scheduler.runTaskAsync(
                owner,
                () -> {
                    seen.set(Thread.currentThread().getContextClassLoader());
                    done.countDown();
                });
        scheduler.runTaskAsync(
                owner,
                () -> {
                    done.countDown();
                    throw new IllegalStateException("async boom");
                });
        scheduler.runTaskLaterAsync(
                owner,
                1,
                () -> {
                    throw new IllegalStateException("delayed async boom");
                });
        assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
        ticks.tick(1);

        // The throw never escapes the pool thread; both failures are counted by the boundary and
        // the body ran with the plugin's context loader.
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (owner.stats().calls() < 3 && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertThat(owner.stats().failures()).isEqualTo(2);
        assertThat(owner.stats().calls()).isEqualTo(3);
        assertThat(seen.get()).isSameAs(layer);
    }

    @Test
    void shutdownNeverInterruptsAndWaitsForARunningTask() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>();
        scheduler.runTaskAsync(
                owner,
                () -> {
                    started.countDown();
                    try {
                        release.await();
                        outcome.set("saved");
                    } catch (InterruptedException e) {
                        outcome.set("interrupted");
                    }
                });
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        Thread releaser =
                new Thread(() -> {
                    sleep(200);
                    release.countDown();
                });
        releaser.start();

        assertThat(scheduler.shutdown(Duration.ofSeconds(10))).isEmpty();

        assertThat(outcome.get()).isEqualTo("saved");
    }

    @Test
    void tasksWaitingForAThreadStillRunAfterTheOwnerIsDisabled() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger saved = new AtomicInteger();
        for (int i = 0; i < 10; i++) {
            scheduler.runTaskAsync(
                    owner,
                    () -> {
                        try {
                            release.await();
                            saved.incrementAndGet();
                        } catch (InterruptedException e) {
                            throw new AssertionError(e);
                        }
                    });
        }

        // The order of a server stop: every waiting task gets a thread, then the plugin is
        // disabled, then the scheduler waits.
        scheduler.startQueuedAsync();
        owner.retire();
        release.countDown();

        assertThat(scheduler.shutdown(Duration.ofSeconds(10))).isEmpty();
        assertThat(saved.get()).isEqualTo(10);
    }

    @Test
    void aWaitingTaskOfADisabledPluginIsNotDropped() {
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger saved = new AtomicInteger();
        for (int i = 0; i < 5; i++) {
            scheduler.runTaskAsync(
                    owner,
                    () -> {
                        try {
                            release.await();
                            saved.incrementAndGet();
                        } catch (InterruptedException e) {
                            throw new AssertionError(e);
                        }
                    });
        }
        owner.retire();
        release.countDown();

        assertThat(scheduler.shutdown(Duration.ofSeconds(10))).isEmpty();
        assertThat(saved.get()).isEqualTo(5);
    }

    @Test
    void shutdownGivesUpAfterTheGraceAndNamesTheOwnerStillRunning() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        scheduler.runTaskAsync(
                owner,
                () -> {
                    started.countDown();
                    try {
                        release.await();
                    } catch (InterruptedException e) {
                        throw new AssertionError(e);
                    }
                });
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();

        assertThat(scheduler.shutdown(Duration.ofMillis(100))).containsExactly(owner);

        release.countDown();
    }

    @Test
    void shutdownDoesNotWaitForADetachedTaskAndDoesNotInterruptIt() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>();
        scheduler.runTaskAsync(
                owner,
                (DetachedTask)
                        () -> {
                            started.countDown();
                            try {
                                release.await();
                                outcome.set("finished");
                            } catch (InterruptedException e) {
                                outcome.set("interrupted");
                            }
                            done.countDown();
                        });
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();

        // Far longer than the test may take: the call must not wait for the task at all.
        assertThat(scheduler.shutdown(Duration.ofMinutes(5))).isEmpty();
        assertThat(outcome.get()).isNull();

        release.countDown();
        assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(outcome.get()).isEqualTo("finished");
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void idleTickAllocatesNothing() {
        com.sun.management.ThreadMXBean mx =
                (com.sun.management.ThreadMXBean)
                        java.lang.management.ManagementFactory.getThreadMXBean();
        ticks.tick(100_000);
        long id = Thread.currentThread().threadId();
        long before = mx.getThreadAllocatedBytes(id);
        ticks.tick(100_000);
        long after = mx.getThreadAllocatedBytes(id);

        // ManualTicks iterates a copy-on-write list (an iterator per tick); the scheduler itself
        // adds nothing. 100k iterators of 24-32 bytes stay under 4 MB, a task list would not.
        assertThat(after - before).isLessThan(4_000_000);
    }
}
