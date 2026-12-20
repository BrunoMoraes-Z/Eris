// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.Atm10Pack.Run;
import dev.brms.eris.testkit.Boots.Command;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Opt-in (needs the ATM10 extraction of {@link Atm10Pack}): the 468-mod pack with the fixture
 * plugins, one of them granted NMS access ({@code config/eris/nms-plugins.txt}), against the same
 * pack without plugins. It checks that the plugin machinery, the command-node conversion and the
 * login Mixins coexist with the pack: every plugin enables, FTB Ranks sees the same command nodes
 * with and without plugins, no WARN or ERROR appears that the plain Eris run did not log, and the
 * server stops with exit code 0 (the stop Mixin is active only with plugins).
 */
class Atm10PluginsTest {

    private static final Pattern COMMAND_NODES = Pattern.compile("Loaded (\\d+) command nodes");

    private static final Command STATUS =
            new Command("eris status", line -> line.contains("Eris platform | plugins active"));

    private static final Command PLUGINS =
            new Command("eris plugins", line -> line.contains("Plugins ("));

    @Test
    void pluginsAndAnNmsGrantRunOnTheFullPackAsCleanlyAsWithoutPlugins() throws Exception {
        Atm10Pack.root();
        Atm10Pack.prepare(LaunchMode.ERIS);
        Path dir = Atm10Pack.directory(LaunchMode.ERIS);

        Run plain =
                Atm10Pack.run(
                        LaunchMode.ERIS,
                        "plugins-plain",
                        Duration.ZERO,
                        Duration.ofSeconds(30),
                        true,
                        List.of(STATUS));

        Path plugins = Files.createDirectories(dir.resolve("plugins"));
        Path config = Files.createDirectories(dir.resolve("config").resolve("eris"));
        Path grant = config.resolve("nms-plugins.txt");
        List<Path> jars =
                List.of(
                        plugins.resolve("hello.jar"),
                        plugins.resolve("login.jar"),
                        plugins.resolve("nms-granted.jar"));
        Files.copy(TestEnvironment.helloPlugin(), jars.get(0), StandardCopyOption.REPLACE_EXISTING);
        Files.copy(TestEnvironment.loginPlugin(), jars.get(1), StandardCopyOption.REPLACE_EXISTING);
        Files.copy(
                TestEnvironment.nmsGrantedPlugin(),
                jars.get(2),
                StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(grant, "# Atm10PluginsTest\nNmsGranted\n");
        Run withPlugins;
        try {
            withPlugins =
                    Atm10Pack.run(
                            LaunchMode.ERIS,
                            "plugins-granted",
                            Duration.ZERO,
                            Duration.ofSeconds(30),
                            true,
                            List.of(STATUS, PLUGINS));
        } finally {
            for (Path jar : jars) {
                Files.deleteIfExists(jar);
            }
            Files.deleteIfExists(grant);
        }

        System.out.println("ATM10 plain /eris status: " + plain.answers().get(0));
        System.out.println("ATM10 plugins /eris status: " + withPlugins.answers().get(0));
        System.out.println("ATM10 plugins /eris plugins: " + withPlugins.answers().get(1));
        System.out.println("ATM10 FTB Ranks plain: " + nodes(plain));
        System.out.println("ATM10 FTB Ranks with plugins: " + nodes(withPlugins));

        assertThat(plain.exitCode()).as("plain exit code").isZero();
        assertThat(withPlugins.exitCode()).as("plugins exit code (clean stop)").isZero();
        assertThat(plain.newCrashReports()).isEmpty();
        assertThat(withPlugins.newCrashReports()).isEmpty();

        assertThat(withPlugins.answers().get(0)).contains("plugins active: true");
        assertThat(withPlugins.answers().get(1)).contains("Plugins (3)");
        assertThat(withPlugins.lines().stream().filter(line -> line.contains("[ENABLED]")).count())
                .as("plugin lines in state ENABLED")
                .isGreaterThanOrEqualTo(2); // the answer line itself was removed from the log
        assertThat(withPlugins.lines())
                .anyMatch(line -> line.contains("Eris enabled 3 of 3 plugin(s)"));

        // The plugins do not change what FTB Ranks counts: it runs before plugins enable.
        assertThat(
                        FtbRanksNodes.canonical(
                                nodes(withPlugins), 0, Math.max(nodes(plain), nodes(withPlugins))))
                .as("FTB Ranks command nodes (Twilight Forest game-rule race tolerated)")
                .isEqualTo(
                        FtbRanksNodes.canonical(
                                nodes(plain), 0, Math.max(nodes(plain), nodes(withPlugins))));

        // Mixins (platform, login, kick, stop) coexist with the pack.
        assertThat(
                        withPlugins.lines().stream()
                                .filter(l -> StressTest.MIXIN_FAILURE.matcher(l).find()))
                .as("Mixin failure signatures")
                .isEmpty();
        assertThat(
                        LogParser.parse(withPlugins.lines()).stream()
                                .filter(LogEntry::isWarnOrWorse)
                                .filter(StressTest::involvesEris)
                                .map(LogNormalizer::key))
                .as("WARN/ERROR involving Eris")
                .isEmpty();

        // The vanilla-protocol join ends the same way with and without plugins.
        assertThat(withPlugins.join().joined()).isEqualTo(plain.join().joined());
        assertThat(withPlugins.join().disconnectReason())
                .isEqualTo(plain.join().disconnectReason());

        // Twilight Forest's game-rule race moves FTB Ranks' count by two on either run.
        int reference =
                Math.max(
                        FtbRanksNodes.count(plain.bootEntries()).orElseThrow(),
                        FtbRanksNodes.count(withPlugins.bootEntries()).orElseThrow());
        ParityComparison boot =
                ParityComparison.compare(
                        FtbRanksNodes.canonical(plain.bootEntries(), 0, reference),
                        FtbRanksNodes.canonical(withPlugins.bootEntries(), 0, reference),
                        false,
                        LogNormalizer.Profile.MODPACK);
        assertThat(boot.newProblems()).as("new WARN/ERROR at boot with plugins").isEmpty();
        assertThat(boot.missing()).as("lines lost with plugins").isEmpty();

        Set<String> seen = new TreeSet<>();
        problems(plain).forEach(seen::add);
        assertThat(problems(withPlugins).stream().filter(k -> !seen.contains(k)))
                .as("WARN/ERROR after boot with plugins but never without them")
                .isEmpty();
    }

    private static int nodes(Run run) {
        for (String line : run.lines()) {
            if (line.contains("[FTB Ranks/]")) {
                Matcher m = COMMAND_NODES.matcher(line);
                if (m.find()) {
                    return Integer.parseInt(m.group(1));
                }
            }
        }
        throw new IllegalStateException("FTB Ranks did not log its command nodes");
    }

    private static List<String> problems(Run run) {
        return java.util.stream.Stream.concat(
                        run.bootEntries().stream(), run.afterBootEntries().stream())
                .filter(LogEntry::isWarnOrWorse)
                .map(e -> LogNormalizer.key(e, LogNormalizer.Profile.MODPACK))
                .filter(k -> !k.isEmpty())
                .toList();
    }
}
