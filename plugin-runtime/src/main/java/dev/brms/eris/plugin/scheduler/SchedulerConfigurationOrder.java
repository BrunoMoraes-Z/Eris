// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.scheduler;

import dev.brms.eris.bridge.ConfigurationOrderPort;
import java.util.Objects;

/**
 * {@link ConfigurationOrderPort} over the plugin {@link Scheduler} (ADR-018 Amendment D). The task
 * is queued like a delay-0 plugin task, so it runs after every task queued before it, in the same
 * tick or a later one, and it is owned by the server so no plugin's disable cancels it.
 */
public final class SchedulerConfigurationOrder implements ConfigurationOrderPort {

    private final Scheduler scheduler;

    public SchedulerConfigurationOrder(Scheduler scheduler) {
        this.scheduler = Objects.requireNonNull(scheduler);
    }

    @Override
    public void afterPluginInboundHops(Runnable task) {
        scheduler.runServerTask(Objects.requireNonNull(task));
    }
}
