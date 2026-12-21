// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import io.papermc.paper.threadedregions.scheduler.AsyncScheduler;
import io.papermc.paper.threadedregions.scheduler.EntityScheduler;
import io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler;
import io.papermc.paper.threadedregions.scheduler.RegionScheduler;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;

/**
 * Paper's region-style schedulers ({@code getGlobalRegionScheduler}, {@code getRegionScheduler},
 * {@code getAsyncScheduler}) on a server that is not regionised, as in plain Paper: the global and
 * region schedulers run on the main thread at tick granularity, the async scheduler on the async
 * pool. They sit on {@link ErisScheduler}, so every task runs inside its plugin's failure boundary
 * and is cancelled with the plugin. PlaceholderAPI builds its scheduler from these.
 *
 * <p>Known difference: there are no regions, so a region task ignores its world and chunk. An
 * entity scheduler runs on the main thread too; when the entity is no longer valid at the moment a
 * task is due (a player who left), the {@code retired} callback runs instead, as Paper does. Paper
 * also runs the retired callback of a scheduler that is retired while a task is queued, which is
 * the same moment here.
 */
final class ErisThreadedSchedulers {

    private final BukkitScheduler scheduler;
    private final Global global = new Global();
    private final Region region = new Region();
    private final Async async = new Async();

    ErisThreadedSchedulers(BukkitScheduler scheduler) {
        this.scheduler = scheduler;
    }

    /** The entity scheduler SkinsRestorer's {@code runSyncToEntity} and Folia-aware plugins use. */
    EntityScheduler entity(org.bukkit.entity.Entity entity) {
        return new Entity(entity);
    }

    GlobalRegionScheduler global() {
        return global;
    }

    RegionScheduler region() {
        return region;
    }

    AsyncScheduler async() {
        return async;
    }

    /** The handle a plugin gets: state is tracked here, the work is a Bukkit task. */
    private static final class Handle implements ScheduledTask {

        private final Plugin plugin;
        private final boolean repeating;
        private final AtomicReference<ExecutionState> state =
                new AtomicReference<>(ExecutionState.IDLE);
        private volatile BukkitTask task;

        Handle(Plugin plugin, boolean repeating) {
            this.plugin = plugin;
            this.repeating = repeating;
        }

        void bind(BukkitTask task) {
            this.task = task;
        }

        /** The body of every scheduled run. */
        void run(Consumer<ScheduledTask> action) {
            if (!state.compareAndSet(ExecutionState.IDLE, ExecutionState.RUNNING)) {
                return;
            }
            try {
                action.accept(this);
            } finally {
                if (!state.compareAndSet(
                        ExecutionState.RUNNING,
                        repeating ? ExecutionState.IDLE : ExecutionState.FINISHED)) {
                    // Cancelled while running.
                    state.set(ExecutionState.CANCELLED);
                    cancelTask();
                }
            }
        }

        private void cancelTask() {
            BukkitTask bound = task;
            if (bound != null) {
                bound.cancel();
            }
        }

        @Override
        public Plugin getOwningPlugin() {
            return plugin;
        }

        @Override
        public boolean isRepeatingTask() {
            return repeating;
        }

        @Override
        public CancelledState cancel() {
            while (true) {
                ExecutionState current = state.get();
                switch (current) {
                    case CANCELLED, CANCELLED_RUNNING -> {
                        return repeating
                                ? CancelledState.NEXT_RUNS_CANCELLED_ALREADY
                                : CancelledState.CANCELLED_ALREADY;
                    }
                    case FINISHED -> {
                        return CancelledState.ALREADY_EXECUTED;
                    }
                    case RUNNING -> {
                        if (state.compareAndSet(current, ExecutionState.CANCELLED_RUNNING)) {
                            cancelTask();
                            return repeating
                                    ? CancelledState.NEXT_RUNS_CANCELLED
                                    : CancelledState.RUNNING;
                        }
                    }
                    case IDLE -> {
                        if (state.compareAndSet(current, ExecutionState.CANCELLED)) {
                            cancelTask();
                            return repeating
                                    ? CancelledState.NEXT_RUNS_CANCELLED
                                    : CancelledState.CANCELLED_BY_CALLER;
                        }
                    }
                }
            }
        }

        @Override
        public ExecutionState getExecutionState() {
            return state.get();
        }
    }

    private static long ticks(long time, TimeUnit unit) {
        long millis = unit.toMillis(time);
        return Math.max(1, (millis + 49) / 50);
    }

    private static void requireDelay(long delay) {
        if (delay < 1) {
            throw new IllegalArgumentException("Delay ticks may not be <= 0");
        }
    }

    private static void requirePeriod(long initialDelay, long period) {
        requireDelay(initialDelay);
        if (period < 1) {
            throw new IllegalArgumentException("Period ticks may not be <= 0");
        }
    }

    /** Tasks on the main thread, shared by the global and region schedulers. */
    private final class Global implements GlobalRegionScheduler {

        @Override
        public void execute(Plugin plugin, Runnable run) {
            scheduler.runTask(plugin, run);
        }

        @Override
        public ScheduledTask run(Plugin plugin, Consumer<ScheduledTask> task) {
            Handle handle = new Handle(plugin, false);
            handle.bind(scheduler.runTask(plugin, () -> handle.run(task)));
            return handle;
        }

        @Override
        public ScheduledTask runDelayed(Plugin plugin, Consumer<ScheduledTask> task, long delay) {
            requireDelay(delay);
            Handle handle = new Handle(plugin, false);
            handle.bind(scheduler.runTaskLater(plugin, () -> handle.run(task), delay));
            return handle;
        }

        @Override
        public ScheduledTask runAtFixedRate(
                Plugin plugin, Consumer<ScheduledTask> task, long initialDelay, long period) {
            requirePeriod(initialDelay, period);
            Handle handle = new Handle(plugin, true);
            handle.bind(
                    scheduler.runTaskTimer(plugin, () -> handle.run(task), initialDelay, period));
            return handle;
        }

        @Override
        public void cancelTasks(Plugin plugin) {
            scheduler.cancelTasks(plugin);
        }
    }

    private final class Region implements RegionScheduler {

        @Override
        public void execute(Plugin plugin, World world, int chunkX, int chunkZ, Runnable run) {
            global.execute(plugin, run);
        }

        @Override
        public ScheduledTask run(
                Plugin plugin, World world, int chunkX, int chunkZ, Consumer<ScheduledTask> task) {
            return global.run(plugin, task);
        }

        @Override
        public ScheduledTask runDelayed(
                Plugin plugin,
                World world,
                int chunkX,
                int chunkZ,
                Consumer<ScheduledTask> task,
                long delayTicks) {
            return global.runDelayed(plugin, task, delayTicks);
        }

        @Override
        public ScheduledTask runAtFixedRate(
                Plugin plugin,
                World world,
                int chunkX,
                int chunkZ,
                Consumer<ScheduledTask> task,
                long initialDelayTicks,
                long periodTicks) {
            return global.runAtFixedRate(plugin, task, initialDelayTicks, periodTicks);
        }
    }

    private final class Async implements AsyncScheduler {

        @Override
        public ScheduledTask runNow(Plugin plugin, Consumer<ScheduledTask> task) {
            Handle handle = new Handle(plugin, false);
            handle.bind(scheduler.runTaskAsynchronously(plugin, () -> handle.run(task)));
            return handle;
        }

        @Override
        public ScheduledTask runDelayed(
                Plugin plugin, Consumer<ScheduledTask> task, long delay, TimeUnit unit) {
            Handle handle = new Handle(plugin, false);
            handle.bind(
                    scheduler.runTaskLaterAsynchronously(
                            plugin, () -> handle.run(task), ticks(delay, unit)));
            return handle;
        }

        @Override
        public ScheduledTask runAtFixedRate(
                Plugin plugin,
                Consumer<ScheduledTask> task,
                long initialDelay,
                long period,
                TimeUnit unit) {
            Handle handle = new Handle(plugin, true);
            handle.bind(
                    scheduler.runTaskTimerAsynchronously(
                            plugin,
                            () -> handle.run(task),
                            ticks(initialDelay, unit),
                            ticks(period, unit)));
            return handle;
        }

        @Override
        public void cancelTasks(Plugin plugin) {
            scheduler.cancelTasks(plugin);
        }
    }

    private final class Entity implements EntityScheduler {

        private final org.bukkit.entity.Entity entity;

        Entity(org.bukkit.entity.Entity entity) {
            this.entity = entity;
        }

        /** The body of every run: the task while the entity is valid, else the retired callback. */
        private Runnable guard(Runnable task, Runnable retired) {
            return () -> {
                if (entity.isValid()) {
                    task.run();
                } else if (retired != null) {
                    retired.run();
                }
            };
        }

        @Override
        public boolean execute(Plugin plugin, Runnable run, Runnable retired, long delay) {
            if (!entity.isValid()) {
                return false;
            }
            Runnable body = guard(run, retired);
            if (delay <= 0) {
                scheduler.runTask(plugin, body);
            } else {
                scheduler.runTaskLater(plugin, body, delay);
            }
            return true;
        }

        @Override
        public ScheduledTask run(Plugin plugin, Consumer<ScheduledTask> task, Runnable retired) {
            if (!entity.isValid()) {
                return null;
            }
            Handle handle = new Handle(plugin, false);
            handle.bind(
                    scheduler.runTask(
                            plugin, guard(() -> handle.run(task), () -> retire(handle, retired))));
            return handle;
        }

        @Override
        public ScheduledTask runDelayed(
                Plugin plugin, Consumer<ScheduledTask> task, Runnable retired, long delayTicks) {
            requireDelay(delayTicks);
            if (!entity.isValid()) {
                return null;
            }
            Handle handle = new Handle(plugin, false);
            handle.bind(
                    scheduler.runTaskLater(
                            plugin,
                            guard(() -> handle.run(task), () -> retire(handle, retired)),
                            delayTicks));
            return handle;
        }

        @Override
        public ScheduledTask runAtFixedRate(
                Plugin plugin,
                Consumer<ScheduledTask> task,
                Runnable retired,
                long initialDelayTicks,
                long periodTicks) {
            requirePeriod(initialDelayTicks, periodTicks);
            if (!entity.isValid()) {
                return null;
            }
            Handle handle = new Handle(plugin, true);
            handle.bind(
                    scheduler.runTaskTimer(
                            plugin,
                            guard(() -> handle.run(task), () -> retire(handle, retired)),
                            initialDelayTicks,
                            periodTicks));
            return handle;
        }

        private void retire(Handle handle, Runnable retired) {
            handle.cancel();
            if (retired != null) {
                retired.run();
            }
        }
    }
}
