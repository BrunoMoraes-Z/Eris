// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.plugin.scheduler.ScheduledTask;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

/** A {@link BukkitTask} over a runtime {@link ScheduledTask}. */
final class ErisTask implements BukkitTask {

    private final Plugin owner;
    private final boolean sync;
    private volatile ScheduledTask delegate;

    ErisTask(Plugin owner, boolean sync) {
        this.owner = owner;
        this.sync = sync;
    }

    void bind(ScheduledTask delegate) {
        this.delegate = delegate;
    }

    @Override
    public int getTaskId() {
        return delegate.id();
    }

    @Override
    public Plugin getOwner() {
        return owner;
    }

    @Override
    public boolean isSync() {
        return sync;
    }

    @Override
    public boolean isCancelled() {
        return delegate.isCancelled();
    }

    @Override
    public void cancel() {
        delegate.cancel();
    }

    boolean repeating() {
        return delegate.period() > 0;
    }
}
