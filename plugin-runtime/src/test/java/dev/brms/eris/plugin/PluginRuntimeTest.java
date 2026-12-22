// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.boundary.FailureBoundary;
import dev.brms.eris.plugin.descriptor.YamlTreeParser;
import dev.brms.eris.plugin.event.EventBus;
import dev.brms.eris.plugin.loader.PluginClassLoader;
import dev.brms.eris.plugin.scheduler.Scheduler;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** The orchestration: load order, dependency gating, failure isolation and trip handling. */
class PluginRuntimeTest {

    @TempDir Path plugins;

    private final ManualTicks ticks = new ManualTicks();
    private final Scheduler scheduler = new Scheduler(ticks, 2, 64, System.getLogger("test"));
    private final EventBus bus = new EventBus(e -> false);
    private final List<String> log = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, Consumer<LoadedPlugin>> onEnable = new HashMap<>();
    private final Map<String, Consumer<LoadedPlugin>> onDisable = new HashMap<>();
    private final PluginHost host = new ScriptedHost();
    private final PluginRuntime runtime =
            new PluginRuntime(
                    host,
                    getClass().getClassLoader(),
                    bus,
                    scheduler,
                    ticks::isMainThread,
                    System.getLogger("test"));

    @AfterEach
    void close() {
        scheduler.close();
    }

    private final class ScriptedHost implements PluginHost {
        @Override
        public YamlTreeParser yaml() {
            return in ->
                    new Yaml(new SafeConstructor(new LoaderOptions()))
                            .load(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }

        @Override
        public PluginClassLoader createClassLoader(
                LoadedPlugin plugin,
                ClassLoader parent,
                Function<String, PluginClassLoader> registry)
                throws IOException {
            return new PluginClassLoader(plugin.name(), plugin.jar(), parent, List.of(), registry);
        }

        @Override
        public PluginInstance instantiate(LoadedPlugin plugin) {
            return new PluginInstance() {
                @Override
                public void load() {
                    log.add("load " + plugin.name());
                }

                @Override
                public void enable() {
                    log.add("enable " + plugin.name());
                    onEnable.getOrDefault(plugin.name(), p -> {}).accept(plugin);
                }

                @Override
                public void disable() {
                    log.add("disable " + plugin.name());
                    onDisable.getOrDefault(plugin.name(), p -> {}).accept(plugin);
                }
            };
        }
    }

    private void jar(String name, String extraYaml) throws IOException {
        try (OutputStream out = Files.newOutputStream(plugins.resolve(name + ".jar"));
                ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("paper-plugin.yml"));
            zip.write(
                    ("name: " + name + "\nmain: x.Main\nversion: '1'\n" + extraYaml)
                            .getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
    }

    private static String serverDep(String name, String load, boolean required) {
        return "dependencies:\n  server:\n    "
                + name
                + ": {load: "
                + load
                + ", required: "
                + required
                + "}\n";
    }

    private PluginState state(String name) {
        return runtime.plugin(name).orElseThrow().state();
    }

    @Test
    void requiredOmitDependencyThatSortsLaterStillLoads() throws Exception {
        jar("Alpha", serverDep("Zeta", "OMIT", true));
        jar("Zeta", "");

        runtime.loadAll(plugins);
        runtime.enableAll();

        assertThat(state("Alpha")).isEqualTo(PluginState.ENABLED);
        assertThat(state("Zeta")).isEqualTo(PluginState.ENABLED);
    }

    @Test
    void requiredAfterDependencyLoadsAfterAndDoesNotBlockTheDeclaringPlugin() throws Exception {
        jar("A", serverDep("B", "AFTER", true));
        jar("B", "");

        runtime.loadAll(plugins);
        runtime.enableAll();

        assertThat(log).containsSubsequence("load A", "load B", "enable A", "enable B");
        assertThat(state("A")).isEqualTo(PluginState.ENABLED);
        assertThat(state("B")).isEqualTo(PluginState.ENABLED);
    }

    @Test
    void loadsAllBeforeEnablingAnyInDependencyOrder() throws Exception {
        jar("Client", serverDep("Core", "BEFORE", true));
        jar("Core", "");

        runtime.loadAll(plugins);
        runtime.enableAll();

        assertThat(log).containsExactly("load Core", "load Client", "enable Core", "enable Client");
    }

    @Test
    void startupPluginsEnableFirstAndPostworldOnesWaitForTheirStage() throws Exception {
        jar("Early", "load: STARTUP\n");
        jar("Late", "");

        runtime.loadAll(plugins);
        runtime.enableStage(dev.brms.eris.plugin.descriptor.LoadStage.STARTUP);

        assertThat(state("Early")).isEqualTo(PluginState.ENABLED);
        assertThat(state("Late")).isEqualTo(PluginState.LOADED);

        runtime.enableStage(dev.brms.eris.plugin.descriptor.LoadStage.POSTWORLD);

        assertThat(state("Late")).isEqualTo(PluginState.ENABLED);
        assertThat(log).containsSubsequence("enable Early", "enable Late");
    }

    @Test
    void aDependencyOfAStartupPluginIsPromotedToStartup() throws Exception {
        jar("Client", "load: STARTUP\n" + serverDep("Core", "BEFORE", true));
        jar("Core", "");

        runtime.loadAll(plugins);
        runtime.enableStage(dev.brms.eris.plugin.descriptor.LoadStage.STARTUP);

        assertThat(state("Core")).isEqualTo(PluginState.ENABLED);
        assertThat(state("Client")).isEqualTo(PluginState.ENABLED);
        assertThat(log).containsSubsequence("enable Core", "enable Client");
    }

    @Test
    void failingDependencyFailsItsDependentButNotOthers() throws Exception {
        jar("Client", serverDep("Core", "BEFORE", true));
        jar("Core", "");
        jar("Other", "");
        onEnable.put(
                "Core",
                p -> {
                    throw new IllegalStateException("boom");
                });

        runtime.loadAll(plugins);
        runtime.enableAll();

        assertThat(state("Core")).isEqualTo(PluginState.FAILED);
        assertThat(state("Client")).isEqualTo(PluginState.FAILED);
        assertThat(runtime.plugin("Client").orElseThrow().failure()).contains("Core");
        assertThat(state("Other")).isEqualTo(PluginState.ENABLED);
        assertThat(log).contains("disable Core"); // onDisable runs after a failed onEnable
    }

    @Test
    void tripOnAnAsyncThreadDisablesThePluginOnTheNextTick() throws Exception {
        jar("Bad", "");
        onEnable.put(
                "Bad",
                p -> {
                    for (int i = 0; i < 12; i++) {
                        scheduler.runTaskAsync(
                                p.boundary(),
                                () -> {
                                    throw new IllegalStateException("async boom");
                                });
                    }
                });
        runtime.loadAll(plugins);
        runtime.enableAll();
        LoadedPlugin bad = runtime.plugin("Bad").orElseThrow();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!bad.boundary().tripped() && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }

        assertThat(bad.boundary().tripped()).isTrue();
        assertThat(bad.state()).isEqualTo(PluginState.ENABLED); // waiting for the main thread
        // The flag is set before the trip callback queues the disable, so the first tick can come
        // too early (a race this test used to lose about two runs in three): tick until it runs.
        deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (bad.state() != PluginState.DISABLED && System.nanoTime() < deadline) {
            ticks.tick(1);
            Thread.sleep(2);
        }

        assertThat(bad.state()).isEqualTo(PluginState.DISABLED);
        assertThat(log).contains("disable Bad");
    }

    @Test
    void aRepeatingTaskThatTripsItsPluginStopsBeingRescheduled() throws Exception {
        jar("Loop", "");
        onEnable.put(
                "Loop",
                p ->
                        scheduler.runTaskTimer(
                                p.boundary(),
                                1,
                                1,
                                () -> {
                                    throw new IllegalStateException("loop boom");
                                }));
        runtime.loadAll(plugins);
        runtime.enableAll();

        ticks.tick(20);

        assertThat(state("Loop")).isEqualTo(PluginState.DISABLED);
        assertThat(scheduler.pendingTasks()).isZero();
    }

    @Test
    void disableAllRunsInReverseOrderAndClosesLoaders() throws Exception {
        jar("Client", serverDep("Core", "BEFORE", true));
        jar("Core", "");
        runtime.loadAll(plugins);
        runtime.enableAll();
        PluginClassLoader loader = runtime.plugin("Core").orElseThrow().classLoader();

        runtime.disableAll();

        assertThat(log).containsSubsequence("disable Client", "disable Core");
        assertThat(state("Core")).isEqualTo(PluginState.DISABLED);
        assertThat(loader.getResource("paper-plugin.yml")).isNull(); // URLClassLoader closed
    }

    private static final BuiltIn SPARK =
            new BuiltIn("spark", "me.lucko.spark.bukkit.BukkitSparkPlugin", "refused spark");

    private void sparkPlugin() throws IOException {
        try (OutputStream out = Files.newOutputStream(plugins.resolve("spark.jar"));
                ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("plugin.yml"));
            zip.write(
                    "name: spark\nmain: me.lucko.spark.bukkit.BukkitSparkPlugin\nversion: '1'\n"
                            .getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
    }

    @Test
    void theSparkPluginIsRefusedWhenSparkIsBuiltIn() throws Exception {
        sparkPlugin();
        jar("User", serverDep("spark", "BEFORE", true));
        runtime.builtIns(List.of(SPARK));

        runtime.loadAll(plugins);
        runtime.enableAll();

        assertThat(runtime.plugin("spark")).isEmpty();
        assertThat(state("User")).isEqualTo(PluginState.ENABLED);
        assertThat(log).containsExactly("load User", "enable User");
    }

    @Test
    void aPluginNamedSparkWithAnotherMainClassIsNotRefused() throws Exception {
        jar("spark", "");
        runtime.builtIns(List.of(SPARK));

        runtime.loadAll(plugins);

        assertThat(runtime.plugin("spark")).isPresent();
    }

    @Test
    void withoutABuiltInTheSparkPluginLoadsAndDependOnSparkWithoutItFails() throws Exception {
        sparkPlugin();
        jar("User", serverDep("spark", "BEFORE", true));

        runtime.loadAll(plugins);
        runtime.enableAll();

        assertThat(runtime.plugin("spark")).isPresent();
        assertThat(state("User")).isEqualTo(PluginState.ENABLED);
    }

    @Test
    void dependOnABuiltInNameWorksWithoutAnyPlugin() throws Exception {
        jar("User", serverDep("spark", "BEFORE", true));
        runtime.builtIns(List.of(SPARK));

        runtime.loadAll(plugins);
        runtime.enableAll();

        assertThat(state("User")).isEqualTo(PluginState.ENABLED);
    }

    @Test
    void dependOnSparkFailsCleanlyWhenNothingProvidesIt() throws Exception {
        jar("User", serverDep("spark", "BEFORE", true));

        runtime.loadAll(plugins);

        assertThat(runtime.plugin("User")).isEmpty();
    }

    @Test
    void aPluginDisabledAtRunTimeHasItsQueuedTasksStartedBeforeOnDisable() throws Exception {
        jar("Alpha", "");
        runtime.loadAll(plugins);
        runtime.enableAll();
        LoadedPlugin alpha = runtime.plugin("Alpha").orElseThrow();
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch queued = new CountDownLatch(3);
        for (int i = 0; i < 2; i++) {
            scheduler.runTaskAsync(alpha.boundary(), () -> await(release));
        }
        for (int i = 0; i < 3; i++) {
            scheduler.runTaskAsync(alpha.boundary(), queued::countDown);
        }
        List<Boolean> startedInTime = new ArrayList<>();
        onDisable.put("Alpha", p -> startedInTime.add(await(queued)));

        runtime.disable(alpha, "test");
        release.countDown();

        assertThat(startedInTime).containsExactly(true);
    }

    @Test
    void anErrorDisablingOnePluginDoesNotKeepTheOthersEnabled() throws Exception {
        jar("Alpha", "");
        jar("Beta", "");
        // An Error outside the plugin's own boundary: here from the line that announces Beta's
        // disable, which comes first (reverse order).
        List<String> recorded = Collections.synchronizedList(new ArrayList<>());
        System.Logger recording = SchedulerStopTest.recording(recorded);
        System.Logger failing =
                new System.Logger() {
                    @Override
                    public String getName() {
                        return "failing";
                    }

                    @Override
                    public boolean isLoggable(Level level) {
                        return true;
                    }

                    @Override
                    public void log(
                            Level level, ResourceBundle bundle, String message, Throwable thrown) {
                        if (message.startsWith("Disabling Beta (")) {
                            throw new AssertionError("simulated");
                        }
                        recording.log(level, bundle, message, thrown);
                    }

                    @Override
                    public void log(
                            Level level, ResourceBundle bundle, String message, Object... params) {
                        log(level, bundle, message, (Throwable) null);
                    }
                };
        PluginRuntime fragile =
                new PluginRuntime(
                        host,
                        getClass().getClassLoader(),
                        bus,
                        scheduler,
                        ticks::isMainThread,
                        failing);
        fragile.loadAll(plugins);
        fragile.enableAll();

        fragile.disableAll();

        assertThat(log).contains("disable Alpha");
        assertThat(recorded).anyMatch(line -> line.contains("Disabling Beta failed"));
    }

    @Test
    void tasksFailingAfterTheirPluginWasDisabledNeverTripItsBoundary() throws Exception {
        jar("Alpha", "");
        runtime.loadAll(plugins);
        runtime.enableAll();
        LoadedPlugin alpha = runtime.plugin("Alpha").orElseThrow();
        List<Integer> ran = new ArrayList<>();

        runtime.disableAll();
        for (int i = 0; i < 3 * FailureBoundary.DEFAULT_THRESHOLD; i++) {
            int task = i;
            alpha.boundary()
                    .runAccepted(() -> {
                        ran.add(task);
                        throw new IllegalStateException("disabled");
                    });
        }

        assertThat(alpha.boundary().tripped()).isFalse();
        assertThat(ran).hasSize(3 * FailureBoundary.DEFAULT_THRESHOLD);
    }

    private static boolean await(CountDownLatch latch) {
        try {
            return latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }
}
