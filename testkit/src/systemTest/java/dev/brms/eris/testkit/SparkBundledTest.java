// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.Boots.Boot;
import dev.brms.eris.testkit.Boots.Command;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

/** ADR-021: the bundled spark profiler, the step-aside rule and the plugin side. */
class SparkBundledTest {

    private static final String BUNDLED = "[Eris] INFO bundled spark 1.10.124 enabled";
    private static final String REFUSED =
            "The spark plugin will not be loaded as this server bundles the spark profiler.";
    private static final Command SPARK_TPS =
            new Command("spark tps", line -> line.contains("TPS from last"));

    private static long count(List<String> lines, String needle) {
        return lines.stream().filter(l -> l.contains(needle)).count();
    }

    /** A plugin that claims to be the spark Bukkit plugin; it is refused before its class loads. */
    private static void fakeSparkPlugin(Path plugins) throws IOException {
        try (ZipOutputStream zip =
                new ZipOutputStream(Files.newOutputStream(plugins.resolve("spark-bukkit.jar")))) {
            zip.putNextEntry(new ZipEntry("plugin.yml"));
            zip.write(
                    "name: spark\nmain: me.lucko.spark.bukkit.BukkitSparkPlugin\nversion: '1.10.124'\n"
                            .getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
    }

    @Test
    void bundledSparkLoadsOnceAndPluginsSeeItsApi() throws Exception {
        Path dir = TestEnvironment.newServer("sb-bundled", Map.of(), true);
        TestEnvironment.warmUp(dir, LaunchMode.ERIS, Boots.READY_TIMEOUT);
        Path plugins = Files.createDirectories(dir.resolve("plugins"));
        Files.copy(TestEnvironment.sparkUserPlugin(), plugins.resolve("sparkuser.jar"));
        fakeSparkPlugin(plugins);

        Boot boot = Boots.boot(dir, LaunchMode.ERIS, "sb-bundled", List.of(), List.of(SPARK_TPS));

        assertThat(boot.exitCode()).isZero();
        assertThat(boot.answers().get(0)).contains("TPS from last");
        assertThat(count(boot.lines(), BUNDLED)).as("the one bundled INFO line").isEqualTo(1);
        assertThat(count(boot.lines(), "spark mod found in mods/")).isZero();
        assertThat(
                        boot.lines().stream()
                                .filter(l -> l.matches("\\s*spark 1\\.10\\.124 \\(spark\\)\\s*")))
                .as("spark once in the mod list")
                .hasSize(1);
        assertThat(count(boot.lines(), "Starting background profiler"))
                .as("the seeded config keeps the background profiler off")
                .isZero();
        assertThat(dir.resolve("config/spark/config.json"))
                .content()
                .contains("\"backgroundProfiler\": false");
        assertThat(
                        Files.isRegularFile(
                                dir.resolve(
                                        ".eris/runtime/maven/me/lucko/spark/1.10.124/spark-1.10.124.jar")))
                .isTrue();
        // Plugin side: the spark plugin is refused, the depending plugin gets the API.
        assertThat(count(boot.lines(), REFUSED)).isEqualTo(1);
        assertThat(boot.lines())
                .anyMatch(l -> l.contains("SPARKUSER service=true same=true tps=true spark=false"));
        assertThat(problems(boot)).as("no ERROR, no WARN about spark or Eris").isEmpty();
    }

    @Test
    void aSparkModInModsMakesTheBundledCopyStepAside() throws Exception {
        Path dir = TestEnvironment.newServer("sb-aside", Map.of(), true);
        Files.createDirectories(dir.resolve("mods"));
        // A renamed copy proves the scan reads content, not file names.
        Files.copy(TestEnvironment.sparkJar(), dir.resolve("mods/foo.jar"));
        // A disabled copy does not count and must not matter.
        Files.copy(TestEnvironment.sparkJar(), dir.resolve("mods/spark.jar.disabled"));
        TestEnvironment.warmUp(dir, LaunchMode.ERIS, Boots.READY_TIMEOUT);
        Path plugins = Files.createDirectories(dir.resolve("plugins"));
        Files.copy(TestEnvironment.sparkUserPlugin(), plugins.resolve("sparkuser.jar"));
        fakeSparkPlugin(plugins);

        Boot boot = Boots.boot(dir, LaunchMode.ERIS, "sb-aside", List.of(), List.of(SPARK_TPS));

        assertThat(boot.exitCode()).isZero();
        assertThat(boot.answers().get(0)).contains("TPS from last");
        assertThat(
                        count(
                                boot.lines(),
                                "[Eris] INFO spark mod found in mods/ (foo.jar, 1.10.124): the bundled spark"
                                        + " 1.10.124 is not used."))
                .isEqualTo(1);
        assertThat(count(boot.lines(), BUNDLED)).isZero();
        assertThat(
                        boot.lines().stream()
                                .filter(l -> l.matches("\\s*spark 1\\.10\\.124 \\(spark\\)\\s*")))
                .as("exactly one spark in the mod list")
                .hasSize(1);
        assertThat(boot.lines().stream().filter(l -> l.contains("Found mod file \"foo.jar\"")))
                .as("the pack's copy is the one discovered")
                .hasSize(1);
        assertThat(boot.lines().stream().filter(l -> l.contains("Found mod file \"spark-")))
                .as("the bundled copy is not discovered")
                .isEmpty();
        assertThat(dir.resolve(".eris/runtime/maven/me")).doesNotExist();
        // The pack's copy keeps its own defaults: nothing was seeded for it.
        assertThat(count(boot.lines(), "duplicate")).isZero();
        // Plugins still get the one instance, and the spark plugin is still refused.
        assertThat(count(boot.lines(), REFUSED)).isEqualTo(1);
        assertThat(boot.lines())
                .anyMatch(l -> l.contains("SPARKUSER service=true same=true tps=true spark=false"));
        assertThat(problems(boot)).as("no ERROR, no WARN about spark or Eris").isEmpty();
    }

    @Test
    void theSwitchOffLeavesNoSparkAtAll() throws Exception {
        Path dir = TestEnvironment.newServer("sb-off", Map.of());
        TestEnvironment.warmUp(dir, LaunchMode.ERIS, Boots.READY_TIMEOUT);
        Boot boot = Boots.boot(dir, LaunchMode.ERIS, "sb-off", List.of(), List.of());

        assertThat(boot.exitCode()).isZero();
        assertThat(count(boot.lines(), "spark")).as("any mention of spark").isZero();
        assertThat(dir.resolve(".eris/runtime/maven/me")).doesNotExist();
        assertThat(dir.resolve("config/spark")).doesNotExist();
    }

    /**
     * Every ERROR/FATAL and every WARN logged by spark or Eris themselves. Matched on the logger
     * name, never on message text: vanilla WARNs quote the server path, which may contain "spark".
     */
    private static List<LogEntry> problems(Boot boot) {
        return boot.entries().stream()
                .filter(e ->
                        e.level().equals("ERROR")
                                || e.level().equals("FATAL")
                                || (e.level().equals("WARN")
                                        && (e.logger().startsWith("eris")
                                                || e.logger()
                                                        .toLowerCase(java.util.Locale.ROOT)
                                                        .startsWith("spark")
                                                || e.logger()
                                                        .toLowerCase(java.util.Locale.ROOT)
                                                        .contains("/spark"))))
                .filter(e -> !isSparkShutdownRace(e))
                .toList();
    }

    /**
     * spark's sampler thread reads the world while it stops; if the server is already stopping the
     * read is refused and spark warns. A race inside spark, so it may or may not show.
     */
    private static boolean isSparkShutdownRace(LogEntry entry) {
        return entry.level().equals("WARN")
                && entry.logger().toLowerCase(java.util.Locale.ROOT).contains("spark")
                && entry.message().equals("Exception occurred while getting world info")
                && entry.text()
                        .contains(
                                "java.util.concurrent.RejectedExecutionException: Server already"
                                        + " shutting down");
    }

    /**
     * The shipped default (no {@code eris.toml}, bundled spark, plugins) five boots in a row. Eris
     * is constructed after spark only because of the {@code AFTER} ordering dependency; this
     * repeats the boot to catch a race in that order (a plugin would see an empty SparkProvider).
     */
    @Test
    void bundledSparkWithPluginsBootsFiveTimesInARow() throws Exception {
        Path dir = TestEnvironment.newServer("sb-repeat", Map.of(), true);
        assertThat(dir.resolve("eris.toml"))
                .as("the shipped default has no eris.toml")
                .doesNotExist();
        TestEnvironment.warmUp(dir, LaunchMode.ERIS, Boots.READY_TIMEOUT);
        Path plugins = Files.createDirectories(dir.resolve("plugins"));
        Files.copy(TestEnvironment.sparkUserPlugin(), plugins.resolve("sparkuser.jar"));
        for (int i = 0; i < 5; i++) {
            Boot boot = Boots.boot(dir, LaunchMode.ERIS, "sb-repeat-" + i, List.of(), List.of());
            assertThat(boot.exitCode()).as("boot " + i).isZero();
            assertThat(boot.lines())
                    .as("boot " + i)
                    .anyMatch(l -> l.contains("SPARKUSER service=true same=true tps=true"));
            assertThat(problems(boot)).as("boot " + i + " problems").isEmpty();
        }
        assertThat(dir.resolve("config/spark/config.json"))
                .content()
                .contains("\"backgroundProfiler\": false");
    }
}
