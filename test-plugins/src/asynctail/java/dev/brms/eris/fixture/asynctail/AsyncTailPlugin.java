// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.asynctail;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture: async tasks that write their result only after a while, the way a save does, so that a
 * {@code stop} finds them running. Far more tasks than any server's scheduler pool has threads:
 * Paper starts them all at once. {@code /asynctail short} starts {@value #TASKS} tasks of {@value
 * #SHORT_MILLIS} ms, inside Paper's wait of five seconds; {@code /asynctail long} starts one that
 * outlives it, and {@code /asynctail detached} the same one on the {@code AsyncScheduler}.
 */
public final class AsyncTailPlugin extends JavaPlugin {

    static final int TASKS = 200;
    static final long SHORT_MILLIS = 3_000;
    static final long LONG_MILLIS = 20_000;

    private final AtomicInteger written = new AtomicInteger();
    private final AtomicInteger interrupted = new AtomicInteger();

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
        boolean longRun = args.length > 0 && args[0].equals("long");
        int tasks = longRun ? 1 : TASKS;
        long millis = longRun ? LONG_MILLIS : SHORT_MILLIS;
        Path folder = getDataFolder().toPath();
        for (int i = 0; i < tasks; i++) {
            getServer().getScheduler().runTaskAsynchronously(this, () -> work(folder, millis));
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
        database(getDataFolder().toPath(), "jdbc-disable");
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
        database(folder, "jdbc-async");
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
