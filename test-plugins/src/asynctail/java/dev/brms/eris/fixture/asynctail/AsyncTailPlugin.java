// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.asynctail;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture: async tasks that write their result only after a while, the way a save does, so that a
 * {@code stop} finds them running. Far more tasks than any server's scheduler pool has threads:
 * Paper starts them all at once. {@code /asynctail short} starts {@value #TASKS} tasks that write
 * only once every one of them is running and the plugin is disabled, so none finishes unless each
 * has a thread, and no result depends on how fast the machine is; {@code /asynctail long} starts
 * one that outlives it, and {@code /asynctail detached} the same one on the {@code AsyncScheduler}.
 * {@code /asynctail late} starts one that connects to a database only after the plugins were
 * disabled and the wait ran out. {@code /asynctail read} starts one that keeps reading chunks that
 * are not loaded, and {@code onDisable} joins it.
 */
public final class AsyncTailPlugin extends JavaPlugin {

    static final int TASKS = 200;
    static final long LONG_MILLIS = 20_000;
    // Past the five seconds a stopping server waits.
    static final long LATE_MILLIS = 8_000;

    private final AtomicInteger written = new AtomicInteger();
    private final AtomicInteger interrupted = new AtomicInteger();
    private final CountDownLatch disabling = new CountDownLatch(1);
    private final CountDownLatch allStarted = new CountDownLatch(TASKS);
    private final CountDownLatch lateDone = new CountDownLatch(1);
    private final java.util.concurrent.atomic.AtomicBoolean connects =
            new java.util.concurrent.atomic.AtomicBoolean();
    private volatile CountDownLatch reader;

    /**
     * With the file {@code jdbc-used-before} in the data folder, initialises {@code DriverManager}
     * without the server's drivers in sight, as an earlier use of JDBC by a mod does on Eris, so
     * that a later connection depends on the server's own registration.
     */
    @Override
    public void onEnable() {
        if (!Files.exists(getDataFolder().toPath().resolve("jdbc-used-before"))) {
            return;
        }
        Thread thread = Thread.currentThread();
        ClassLoader context = thread.getContextClassLoader();
        thread.setContextClassLoader(ClassLoader.getPlatformClassLoader());
        try {
            java.sql.DriverManager.getDrivers();
        } finally {
            thread.setContextClassLoader(context);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0 && args[0].equals("detached")) {
            // Paper's AsyncScheduler has its own pool, which a stopping server does not wait for.
            Path folder = getDataFolder().toPath();
            getServer().getAsyncScheduler().runNow(this, task -> work(folder, LONG_MILLIS));
            armLater();
            return true;
        }
        Path folder = getDataFolder().toPath();
        var scheduler = getServer().getScheduler();
        if (args.length > 0 && args[0].equals("read")) {
            CountDownLatch done = new CountDownLatch(1);
            reader = done;
            var world = getServer().getWorlds().get(0);
            scheduler.runTaskAsynchronously(this, () -> read(folder, world, done));
            armLater();
            return true;
        }
        if (args.length > 0 && args[0].equals("long")) {
            scheduler.runTaskAsynchronously(this, () -> work(folder, LONG_MILLIS));
        } else if (args.length > 0 && args[0].equals("late")) {
            keepTheProcessUntilTheLateTaskEnds();
            scheduler.runTaskAsynchronously(this, () -> late(folder));
        } else {
            for (int i = 0; i < TASKS; i++) {
                scheduler.runTaskAsynchronously(this, () -> held(folder));
            }
        }
        armLater();
        return true;
    }

    /** Printed a second later, when every task that can start has started. */
    private void armLater() {
        getServer()
                .getScheduler()
                .runTaskLater(this, () -> getLogger().info("asynctail: armed"), 20);
    }

    /** A save in {@code onDisable}, through the server's SQLite driver. */
    @Override
    public void onDisable() {
        joinReader();
        database(getDataFolder().toPath(), "jdbc-disable");
        disabling.countDown();
    }

    /** As a plugin that waits for its own save: without a limit. */
    private void joinReader() {
        CountDownLatch done = reader;
        if (done == null) {
            return;
        }
        try {
            done.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Reads one new chunk after the other until a read fails, and writes down why. */
    private void read(Path folder, org.bukkit.World world, CountDownLatch done) {
        String end = "none";
        try {
            for (int x = 1_000; ; x++) {
                world.getChunkAt(x, 1_000);
            }
        } catch (IllegalStateException e) {
            end = e.getMessage();
        } finally {
            try {
                Files.createDirectories(folder);
                Files.writeString(folder.resolve("read-end.txt"), "read=" + end + ";");
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            } finally {
                done.countDown();
            }
        }
    }

    /**
     * Without it the JVM may end before the late task runs: the scheduler's threads are daemons. A
     * shutdown hook waits for the task, at most half a minute, as a plugin with its own pool would.
     */
    private void keepTheProcessUntilTheLateTaskEnds() {
        Runtime.getRuntime()
                .addShutdownHook(
                        new Thread(() -> {
                            try {
                                lateDone.await(30, TimeUnit.SECONDS);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                        }));
    }

    private void late(Path folder) {
        try {
            disabling.await();
            Thread.sleep(LATE_MILLIS);
            database(folder, "jdbc-late");
        } catch (InterruptedException e) {
            report(folder, "interrupted", interrupted);
        } finally {
            lateDone.countDown();
        }
    }

    /** One of many tasks: held until all run and the plugin is disabled; one of them connects. */
    private void held(Path folder) {
        try {
            allStarted.countDown();
            allStarted.await();
            disabling.await();
        } catch (InterruptedException e) {
            report(folder, "interrupted", interrupted);
            return;
        }
        if (connects.compareAndSet(false, true)) {
            database(folder, "jdbc-async");
        }
        report(folder, "written", written);
    }

    /** Whether the server's SQLite driver still answers: a save to a database would need it. */
    private synchronized void database(Path folder, String file) {
        String result = "ok";
        try (java.sql.Connection connection =
                java.sql.DriverManager.getConnection("jdbc:sqlite::memory:")) {
            connection.getAutoCommit();
        } catch (java.sql.SQLException e) {
            result = e.getMessage();
        }
        try {
            Files.createDirectories(folder);
            Files.writeString(folder.resolve(file + ".txt"), file + "=" + result + ";");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void work(Path folder, long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            report(folder, "interrupted", interrupted);
            return;
        }
        report(folder, "written", written);
    }

    /** One line per task, appended; the line count is the result. */
    private synchronized void report(Path folder, String file, AtomicInteger counter) {
        int count = counter.incrementAndGet();
        try {
            Files.createDirectories(folder);
            Files.writeString(folder.resolve(file + ".txt"), file + "=" + count + ";");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
