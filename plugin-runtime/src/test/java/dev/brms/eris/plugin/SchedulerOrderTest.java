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

    @Test
    void aClosedSchedulerRejectsAndQueuesNothing() {
        scheduler.close();
        assertThatThrownBy(() -> port.afterPluginInboundHops(() -> {}))
                .isInstanceOf(RejectedExecutionException.class);
        assertThat(scheduler.pendingTasks()).isZero();
    }
}
