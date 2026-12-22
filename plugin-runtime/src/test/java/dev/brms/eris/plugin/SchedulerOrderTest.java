// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.plugin.boundary.FailureBoundary;
import dev.brms.eris.plugin.scheduler.Scheduler;
import dev.brms.eris.plugin.scheduler.SchedulerConfigurationOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import org.junit.jupiter.api.Test;

/** ADR-018 Amendment D.5-3: the order guarantee of {@code ConfigurationOrderPort}. */
class SchedulerOrderTest {

    private final ManualTicks ticks = new ManualTicks();
    private final Scheduler scheduler = new Scheduler(ticks, 1, 4, System.getLogger("test"));
    private final SchedulerConfigurationOrder port = new SchedulerConfigurationOrder(scheduler);
    private final FailureBoundary plugin =
            FailureBoundary.withDefaults("P", System.getLogger("test"), b -> {});

    @Test
    void aTaskQueuedAfterAPluginTaskRunsAfterItInTheSameTick() throws Exception {
        List<String> ran = Collections.synchronizedList(new ArrayList<>());
        scheduler.runTask(plugin, () -> ran.add("plugin"));
        Thread network = new Thread(() -> port.afterPluginInboundHops(() -> ran.add("port")));
        network.start();
        network.join();

        assertThat(ran).as("never inline").isEmpty();
        ticks.tick(1);
        assertThat(ran).containsExactly("plugin", "port");
        scheduler.close();
    }

    @Test
    void theOrderHoldsAcrossATickBoundary() {
        List<String> ran = new ArrayList<>();
        scheduler.runTask(plugin, () -> ran.add("plugin 1"));
        ticks.tick(1);
        // Queued after the first tick: both are due on the second one, in call order.
        scheduler.runTask(plugin, () -> ran.add("plugin 2"));
        port.afterPluginInboundHops(() -> ran.add("port"));
        scheduler.runTask(plugin, () -> ran.add("plugin 3"));
        assertThat(ran).containsExactly("plugin 1");
        ticks.tick(1);
        assertThat(ran).containsExactly("plugin 1", "plugin 2", "port", "plugin 3");
        scheduler.close();
    }

    @Test
    void theTaskIsServerOwnedSoNoPluginCancelsIt() {
        List<String> ran = new ArrayList<>();
        port.afterPluginInboundHops(() -> ran.add("port"));
        scheduler.cancelAll(plugin);
        ticks.tick(1);
        assertThat(ran).containsExactly("port");
        scheduler.close();
    }

    /** ADR-018 E.6: Eris's own failing tasks never stop the next one. */
    @Test
    void failingServerTasksNeverStopTheNextOne() {
        List<String> ran = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            port.afterPluginInboundHops(() -> {
                throw new IllegalStateException("expected by the test");
            });
        }
        ticks.tick(1);
        port.afterPluginInboundHops(() -> ran.add("thirteenth"));
        ticks.tick(1);
        assertThat(ran).containsExactly("thirteenth");
        scheduler.close();
    }

    /** ADR-018 E.6: a task added while the scheduler closes is refused or cleared, never kept. */
    @Test
    void addingDuringCloseLeavesNothingBehind() throws Exception {
        for (int i = 0; i < 2_000; i++) {
            Scheduler closing = new Scheduler(new ManualTicks(), 1, 4, System.getLogger("test"));
            SchedulerConfigurationOrder order = new SchedulerConfigurationOrder(closing);
            CountDownLatch adding = new CountDownLatch(1);
            Thread network =
                    new Thread(() -> {
                        try {
                            for (; ; ) {
                                order.afterPluginInboundHops(() -> {});
                                adding.countDown();
                            }
                        } catch (RejectedExecutionException closed) {
                            // the scheduler closed
                        }
                    });
            network.start();
            adding.await();
            closing.close();
            network.join();
            assertThat(closing.pendingTasks()).as("round " + i).isZero();
        }
    }

    @Test
    void aClosedSchedulerRejectsAndQueuesNothing() {
        scheduler.close();
        assertThatThrownBy(() -> port.afterPluginInboundHops(() -> {}))
                .isInstanceOf(RejectedExecutionException.class);
        assertThat(scheduler.pendingTasks()).isZero();
    }
}
