// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.ResourceBundle;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.tools.ToolProvider;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

/**
 * A binding with one plugin whose async tasks load classes of the plugin's own jar when they run,
 * as a save does, and whose {@code onDisable} runs what the test put there. One per test class:
 * Bukkit's server is set once per JVM.
 */
final class AsyncStopFixture {

    /** How many classes of the jar a task can be the first to load. */
    static final int SAVES = 40;

    final List<String> log = Collections.synchronizedList(new ArrayList<>());
    final CountDownLatch release = new CountDownLatch(1);
    final PaperBinding binding;
    final Plugin plugin;

    AsyncStopFixture(Path tmp) throws IOException {
        Path plugins = Files.createDirectories(tmp.resolve("plugins"));
        build(tmp, plugins.resolve("asyncstop.jar"));
        System.getProperties().put("asyncstop.saved", new AtomicInteger());
        System.getProperties().put("asyncstop.disabled", new AtomicInteger());
        binding =
                new PaperBinding(
                        new FakeBridge(),
                        AsyncStopFixture.class.getClassLoader(),
                        plugins,
                        recording(log));
        binding.start();
        plugin = Bukkit.getPluginManager().getPlugin("AsyncStop");
    }

    static int saved() {
        return ((AtomicInteger) System.getProperties().get("asyncstop.saved")).get();
    }

    static int disabled() {
        return ((AtomicInteger) System.getProperties().get("asyncstop.disabled")).get();
    }

    static void onDisable(Runnable hook) {
        System.getProperties().put("asyncstop.onDisable", hook);
    }

    void async(Runnable body) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, body);
    }

    /** Takes every thread of the pool with tasks that wait for {@link #release}. */
    void occupyThePool() {
        for (int i = 0; i < pool().getCorePoolSize(); i++) {
            async(() -> await(release));
        }
    }

    /** Submits {@link #SAVES} tasks, each loading a class of the plugin's jar when it runs. */
    @SuppressWarnings("unchecked")
    void submitSaves() {
        for (int i = 0; i < SAVES; i++) {
            async(((IntFunction<Runnable>) plugin).apply(i));
        }
    }

    ThreadPoolExecutor pool() {
        try {
            var field = binding.scheduler().getClass().getDeclaredField("async");
            field.setAccessible(true);
            return (ThreadPoolExecutor) field.get(binding.scheduler());
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    static long registeredDrivers() {
        return Collections.list(DriverManager.getDrivers()).stream()
                .filter(driver -> driver.getClass().getSimpleName().equals("LazyDriver"))
                .count();
    }

    static boolean await(CountDownLatch latch) {
        try {
            return latch.await(60, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    static boolean awaitSaves(int count) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (saved() < count && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        return saved() >= count;
    }

    private static void build(Path tmp, Path jar) throws IOException {
        Path sources = Files.createDirectories(tmp.resolve("src"));
        Path classes = Files.createDirectories(tmp.resolve("classes"));
        StringBuilder main =
                new StringBuilder(
                        """
                        package asyncstop;
                        public class Main extends org.bukkit.plugin.java.JavaPlugin
                                implements java.util.function.IntFunction<Runnable> {
                            public void onDisable() {
                                ((java.util.concurrent.atomic.AtomicInteger)
                                        System.getProperties().get("asyncstop.disabled"))
                                        .incrementAndGet();
                                Object hook = System.getProperties().get("asyncstop.onDisable");
                                if (hook != null) ((Runnable) hook).run();
                            }
                            public Runnable apply(int index) {
                                switch (index) {
                        """);
        List<String> arguments =
                new ArrayList<>(
                        List.of(
                                "-d",
                                classes.toString(),
                                "-proc:none",
                                "-nowarn",
                                "-cp",
                                System.getProperty("java.class.path")));
        for (int i = 0; i < SAVES; i++) {
            main.append("case " + i + ": return () -> new Save" + i + "();\n");
            Path save = sources.resolve("Save" + i + ".java");
            Files.writeString(
                    save,
                    "package asyncstop; class Save"
                            + i
                            + " { Save"
                            + i
                            + "() { ((java.util.concurrent.atomic.AtomicInteger)"
                            + " System.getProperties().get(\"asyncstop.saved\"))"
                            + ".incrementAndGet(); } }");
            arguments.add(save.toString());
        }
        main.append("default: return null; } } }\n");
        Path mainSource = sources.resolve("Main.java");
        Files.writeString(mainSource, main);
        arguments.add(mainSource.toString());
        if (ToolProvider.getSystemJavaCompiler()
                        .run(null, null, null, arguments.toArray(String[]::new))
                != 0) {
            throw new IOException("javac failed");
        }
        try (OutputStream out = Files.newOutputStream(jar);
                ZipOutputStream zip = new ZipOutputStream(out);
                var built = Files.list(classes.resolve("asyncstop"))) {
            zip.putNextEntry(new ZipEntry("plugin.yml"));
            zip.write(
                    "name: AsyncStop\nversion: 1\nmain: asyncstop.Main\napi-version: '1.21'\n"
                            .getBytes(StandardCharsets.UTF_8));
            for (Path file : (Iterable<Path>) built::iterator) {
                zip.putNextEntry(new ZipEntry("asyncstop/" + file.getFileName()));
                zip.write(Files.readAllBytes(file));
            }
        }
    }

    private static System.Logger recording(List<String> log) {
        return new System.Logger() {
            @Override
            public String getName() {
                return "asyncstop";
            }

            @Override
            public boolean isLoggable(Level level) {
                return level.getSeverity() >= Level.INFO.getSeverity();
            }

            @Override
            public void log(Level level, ResourceBundle bundle, String message, Throwable thrown) {
                log.add(level + " " + message + (thrown == null ? "" : " :: " + thrown));
            }

            @Override
            public void log(Level level, ResourceBundle bundle, String message, Object... params) {
                log.add(level + " " + message);
            }
        };
    }
}
