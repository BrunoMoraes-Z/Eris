// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedScheduler;
import dev.brms.eris.plugin.boundary.FailureBoundary;
import dev.brms.eris.plugin.scheduler.DetachedTask;
import dev.brms.eris.plugin.scheduler.Scheduler;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;

/**
 * {@link BukkitScheduler} over the runtime {@link Scheduler}. Timing follows Bukkit: a delay of 0
 * or less runs on the next tick. Tasks cancelled by id or by plugin are dropped from the tick
 * queue.
 */
@SuppressWarnings({"rawtypes", "unchecked"})
final class ErisScheduler extends UnsupportedScheduler {

    private final Scheduler scheduler;
    private final Function<Plugin, FailureBoundary> boundaries;
    private final ConcurrentHashMap<Integer, ErisTask> live = new ConcurrentHashMap<>();

    private final BiConsumer<BukkitTask, Throwable> failures;

    /**
     * @param failures hears what a task of the server thread threw, before the boundary does
     */
    ErisScheduler(
            Scheduler scheduler,
            Function<Plugin, FailureBoundary> boundaries,
            BiConsumer<BukkitTask, Throwable> failures) {
        this.failures = failures;
        this.scheduler = scheduler;
        this.boundaries = boundaries;
    }

    private interface Submit {
        dev.brms.eris.plugin.scheduler.ScheduledTask apply(FailureBoundary owner, Runnable body);
    }

    private BukkitTask schedule(Plugin plugin, boolean sync, Consumer<BukkitTask> body, Submit s) {
        return schedule(plugin, sync, false, body, s);
    }

    /**
     * @param detached whether the body is one the server does not wait for when it stops
     */
    private BukkitTask schedule(
            Plugin plugin, boolean sync, boolean detached, Consumer<BukkitTask> body, Submit s) {
        if (plugin == null) {
            throw new IllegalArgumentException("Plugin cannot be null");
        }
        if (!plugin.isEnabled()) {
            throw new IllegalPluginAccessException(
                    "Plugin attempted to register task while disabled");
        }
        ErisTask task = new ErisTask(plugin, sync);
        Runnable wrapped =
                () -> {
                    try {
                        body.accept(task);
                    } catch (Throwable thrown) {
                        if (sync) {
                            failures.accept(task, thrown);
                        }
                        throw thrown;
                    } finally {
                        synchronized (task) { // waits for the scheduling thread to finish binding
                            if (!task.repeating()) {
                                live.remove(task.getTaskId());
                            }
                        }
                    }
                };
        Runnable submitted = detached ? (DetachedTask) wrapped::run : wrapped;
        synchronized (task) {
            task.bind(s.apply(boundaries.apply(plugin), submitted));
            live.put(task.getTaskId(), task);
        }
        return task;
    }

    /**
     * The three async forms of Paper's {@code AsyncScheduler}, whose tasks the server does not wait
     * for when it stops. A negative {@code period} runs once; a delay of 0 runs at once.
     */
    BukkitTask runDetached(Plugin plugin, Runnable task, long delay, long period) {
        return schedule(
                plugin,
                false,
                true,
                of(task),
                (o, b) -> {
                    if (period >= 0) {
                        return scheduler.runTaskTimerAsync(o, delay, period, b);
                    }
                    return delay < 0
                            ? scheduler.runTaskAsync(o, b)
                            : scheduler.runTaskLaterAsync(o, delay, b);
                });
    }

    private static Consumer<BukkitTask> of(Runnable runnable) {
        return t -> runnable.run();
    }

    @Override
    public BukkitTask runTask(Plugin plugin, Runnable task) {
        return schedule(plugin, true, of(task), scheduler::runTask);
    }

    @Override
    public BukkitTask runTask(Plugin plugin, BukkitRunnable task) {
        return runTask(plugin, (Runnable) task);
    }

    @Override
    public void runTask(Plugin plugin, Consumer task) {
        schedule(plugin, true, task, scheduler::runTask);
    }

    @Override
    public BukkitTask runTaskLater(Plugin plugin, Runnable task, long delay) {
        return schedule(plugin, true, of(task), (o, b) -> scheduler.runTaskLater(o, delay, b));
    }

    @Override
    public BukkitTask runTaskLater(Plugin plugin, BukkitRunnable task, long delay) {
        return runTaskLater(plugin, (Runnable) task, delay);
    }

    @Override
    public void runTaskLater(Plugin plugin, Consumer task, long delay) {
        schedule(plugin, true, task, (o, b) -> scheduler.runTaskLater(o, delay, b));
    }

    @Override
    public BukkitTask runTaskTimer(Plugin plugin, Runnable task, long delay, long period) {
        return schedule(
                plugin, true, of(task), (o, b) -> scheduler.runTaskTimer(o, delay, period, b));
    }

    @Override
    public BukkitTask runTaskTimer(Plugin plugin, BukkitRunnable task, long delay, long period) {
        return runTaskTimer(plugin, (Runnable) task, delay, period);
    }

    @Override
    public void runTaskTimer(Plugin plugin, Consumer task, long delay, long period) {
        schedule(plugin, true, task, (o, b) -> scheduler.runTaskTimer(o, delay, period, b));
    }

    @Override
    public BukkitTask runTaskAsynchronously(Plugin plugin, Runnable task) {
        return schedule(plugin, false, of(task), scheduler::runTaskAsync);
    }

    @Override
    public BukkitTask runTaskAsynchronously(Plugin plugin, BukkitRunnable task) {
        return runTaskAsynchronously(plugin, (Runnable) task);
    }

    @Override
    public void runTaskAsynchronously(Plugin plugin, Consumer task) {
        schedule(plugin, false, task, scheduler::runTaskAsync);
    }

    @Override
    public BukkitTask runTaskLaterAsynchronously(Plugin plugin, Runnable task, long delay) {
        return schedule(
                plugin, false, of(task), (o, b) -> scheduler.runTaskLaterAsync(o, delay, b));
    }

    @Override
    public BukkitTask runTaskLaterAsynchronously(Plugin plugin, BukkitRunnable task, long delay) {
        return runTaskLaterAsynchronously(plugin, (Runnable) task, delay);
    }

    @Override
    public void runTaskLaterAsynchronously(Plugin plugin, Consumer task, long delay) {
        schedule(plugin, false, task, (o, b) -> scheduler.runTaskLaterAsync(o, delay, b));
    }

    @Override
    public BukkitTask runTaskTimerAsynchronously(
            Plugin plugin, Runnable task, long delay, long period) {
        return schedule(
                plugin,
                false,
                of(task),
                (o, b) -> scheduler.runTaskTimerAsync(o, delay, period, b));
    }

    @Override
    public BukkitTask runTaskTimerAsynchronously(
            Plugin plugin, BukkitRunnable task, long delay, long period) {
        return runTaskTimerAsynchronously(plugin, (Runnable) task, delay, period);
    }

    @Override
    public void runTaskTimerAsynchronously(Plugin plugin, Consumer task, long delay, long period) {
        schedule(plugin, false, task, (o, b) -> scheduler.runTaskTimerAsync(o, delay, period, b));
    }

    @Override
    public int scheduleSyncDelayedTask(Plugin plugin, Runnable task, long delay) {
        return runTaskLater(plugin, task, delay).getTaskId();
    }

    @Override
    public int scheduleSyncDelayedTask(Plugin plugin, BukkitRunnable task, long delay) {
        return runTaskLater(plugin, task, delay).getTaskId();
    }

    @Override
    public int scheduleSyncDelayedTask(Plugin plugin, Runnable task) {
        return runTask(plugin, task).getTaskId();
    }

    @Override
    public int scheduleSyncDelayedTask(Plugin plugin, BukkitRunnable task) {
        return runTask(plugin, task).getTaskId();
    }

    @Override
    public int scheduleSyncRepeatingTask(Plugin plugin, Runnable task, long delay, long period) {
        return runTaskTimer(plugin, task, delay, period).getTaskId();
    }

    @Override
    public int scheduleSyncRepeatingTask(
            Plugin plugin, BukkitRunnable task, long delay, long period) {
        return runTaskTimer(plugin, task, delay, period).getTaskId();
    }

    @Override
    public int scheduleAsyncDelayedTask(Plugin plugin, Runnable task) {
        return runTaskAsynchronously(plugin, task).getTaskId();
    }

    @Override
    public int scheduleAsyncDelayedTask(Plugin plugin, Runnable task, long delay) {
        return runTaskLaterAsynchronously(plugin, task, delay).getTaskId();
    }

    @Override
    public int scheduleAsyncRepeatingTask(Plugin plugin, Runnable task, long delay, long period) {
        return runTaskTimerAsynchronously(plugin, task, delay, period).getTaskId();
    }

    @Override
    public Future callSyncMethod(Plugin plugin, Callable task) {
        CompletableFuture<Object> future = new CompletableFuture<>();
        runTask(
                plugin,
                () -> {
                    try {
                        future.complete(task.call());
                    } catch (Throwable t) {
                        future.completeExceptionally(t);
                    }
                });
        return future;
    }

    @Override
    public void cancelTask(int id) {
        ErisTask task = live.remove(id);
        if (task != null) {
            task.cancel();
        }
    }

    @Override
    public void cancelTasks(Plugin plugin) {
        scheduler.cancelAll(boundaries.apply(plugin));
        live.values().removeIf(t -> t.getOwner() == plugin);
    }

    @Override
    public boolean isQueued(int id) {
        ErisTask task = live.get(id);
        return task != null && !task.isCancelled();
    }
}
