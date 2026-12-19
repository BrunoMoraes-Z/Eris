// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.boundary.FailureBoundary;
import dev.brms.eris.plugin.scheduler.ScheduledTask;
import dev.brms.eris.plugin.scheduler.Scheduler;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
