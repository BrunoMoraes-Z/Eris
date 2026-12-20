// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.Atm10Pack.Run;
import dev.brms.eris.testkit.Boots.Command;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * The F3 and F4 acceptance of ARCHITECTURE 16 on the real ATM10 server pack. Opt-in: it runs only
 * when {@code -Deris.test.atm10=<dir>} names a directory with two extractions of the server files
 * ({@code atm10-official}, {@code atm10-eris}); see {@link Atm10Pack}. The servers run one after
 * the other, never together:
 *
 * <ol>
 *   <li>official NeoForge (the pack's installer and JVM arguments),
 *   <li>Eris without plugins (same pack files, same JVM arguments),
 *   <li>Eris with the hello fixture plugin.
 * </ol>
 *
 * Each run boots, samples idle MSPT, tries a vanilla-protocol join, soaks for {@code
 * eris.atm10.soakMinutes} (default 10) sampling MSPT every {@code eris.atm10.sampleSeconds}
 * (default 30), and stops. The numbers are written to {@code atm10.md} in the reports directory.
 */
class Atm10Test {

    /** A documented, deliberate difference between two logs. */
    private record Allowed(Pattern key, String reason) {}

    /**
     * Differences between the official and the Eris boot that are not Eris's doing. Every entry
     * carries its reason; nothing is allowed silently.
     */
    private static final List<Allowed> OFFICIAL_VS_ERIS = List.of();

    /**
     * The {@code /eris} tree is registered even when no plugin is loaded (an intended deviation
     * from official, see BASELINE.md). FTB Ranks counts the command nodes of the dispatcher. Eris
     * registers the {@code /eris} tree ({@code eris}, {@code version}, {@code plugins}, {@code
     * status}): exactly four nodes that the official server does not have. The Eris log is
     * corrected by that number before comparing, so any other difference in the count is still a
     * failure.
     */
    private static final int ERIS_COMMAND_NODES = 4;

    private static final Pattern COMMAND_NODES = Pattern.compile("Loaded (\\d+) command nodes");

    private static List<LogEntry> withoutErisCommands(List<LogEntry> entries) {
        return entries.stream()
                .map(entry -> {
                    java.util.regex.Matcher m = COMMAND_NODES.matcher(entry.message());
                    if (!entry.logger().equals("FTB Ranks/") || !m.find()) {
                        return entry;
                    }
                    int count = Integer.parseInt(m.group(1)) - ERIS_COMMAND_NODES;
                    return new LogEntry(
                            entry.level(),
                            entry.thread(),
                            entry.logger(),
                            "Loaded " + count + " command nodes",
                            entry.continuation());
                })
                .toList();
    }

    private static boolean allowed(List<Allowed> list, String key) {
        return list.stream().anyMatch(a -> a.key().matcher(key).find());
    }

    @Test
    void atm10RunsLikeOfficialNeoForgeAndStaysStableWithAPlugin() throws Exception {
        Atm10Pack.root();
        Duration soak = Duration.ofMinutes(Integer.getInteger("eris.atm10.soakMinutes", 10));
        Duration every = Duration.ofSeconds(Integer.getInteger("eris.atm10.sampleSeconds", 30));

        Atm10Pack.prepare(LaunchMode.OFFICIAL);
        Atm10Pack.prepare(LaunchMode.ERIS);

        Run official = Atm10Pack.run(LaunchMode.OFFICIAL, "official", soak, every, true, List.of());
        Run eris =
                Atm10Pack.run(
                        LaunchMode.ERIS,
                        "eris",
                        soak,
                        every,
                        true,
                        List.of(
                                new Command(
                                        "eris status",
                                        line -> line.contains("Eris platform | plugins active"))));

        Path plugins =
                Files.createDirectories(Atm10Pack.directory(LaunchMode.ERIS).resolve("plugins"));
        Path jar = plugins.resolve("hello.jar");
        Files.copy(
                TestEnvironment.helloPlugin(),
                jar,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Run plugin;
        try {
            plugin =
                    Atm10Pack.run(
                            LaunchMode.ERIS,
                            "plugin",
                            soak,
                            every,
                            true,
                            List.of(
                                    new Command("hello", line -> line.contains("Hello, ")),
                                    new Command(
                                            "eris plugins",
                                            line -> line.contains("Hello 1.0.0 [ENABLED]"))));
        } finally {
            Files.deleteIfExists(jar);
        }

        ParityComparison boot =
                ParityComparison.compare(
                        official.bootEntries(),
                        withoutErisCommands(eris.bootEntries()),
                        true,
                        LogNormalizer.Profile.MODPACK);
        ParityComparison pluginBoot =
                ParityComparison.compare(
                        withoutErisCommands(eris.bootEntries()),
                        withoutErisCommands(plugin.bootEntries()),
                        false,
                        LogNormalizer.Profile.MODPACK);
        List<String> erisAfter = problems(eris.afterBootEntries());
        List<String> officialAll = keys(official.bootEntries(), official.afterBootEntries());
        List<String> erisAll = keys(eris.bootEntries(), eris.afterBootEntries());
        List<String> pluginAfter = problems(plugin.afterBootEntries());

        Files.createDirectories(TestEnvironment.reportsDir());
        Files.writeString(
                TestEnvironment.reportsDir().resolve("atm10.md"),
                report(soak, every, official, eris, plugin, boot, pluginBoot));
        System.out.println(report(soak, every, official, eris, plugin, boot, pluginBoot));

        // Reached "Done (" and exit cleanly (Atm10Pack.run throws when Done never comes).
        assertThat(official.exitCode()).as("official exit code").isZero();
        assertThat(eris.exitCode()).as("eris exit code").isZero();
        assertThat(plugin.exitCode()).as("eris + plugin exit code").isZero();
        assertThat(official.newCrashReports()).as("official crash reports").isEmpty();
        assertThat(eris.newCrashReports()).as("eris crash reports").isEmpty();
        assertThat(plugin.newCrashReports()).as("eris + plugin crash reports").isEmpty();

        // ADR-021: the pack ships spark 1.10.124 in mods/, so the bundled copy steps aside, once,
        // and no second instance exists. (The pack's own copy is what is compared with official.)
        for (Run run : List.of(eris, plugin)) {
            assertThat(
                            run.lines().stream()
                                    .filter(l ->
                                            l.equals(
                                                    "[Eris] INFO spark mod found in mods/ (spark-1.10.124-neoforge.jar,"
                                                            + " 1.10.124): the bundled spark 1.10.124 is not used.")))
                    .as("the step-aside line")
                    .hasSize(1);
            assertThat(
                            run.lines().stream()
                                    .filter(l -> l.contains("bundled spark 1.10.124 enabled")))
                    .as("no bundled copy")
                    .isEmpty();
            assertThat(
                            run.lines().stream()
                                    .filter(l ->
                                            l.matches("\\s*spark 1\\.10\\.124 \\(spark\\)\\s*")))
                    .as("one spark in the mod list")
                    .hasSize(1);
        }
        assertThat(Atm10Pack.directory(LaunchMode.ERIS).resolve(".eris/runtime/maven/me"))
                .as("the bundled spark was never extracted")
                .doesNotExist();

        // Parity of the boot, platform lines removed.
        assertThat(boot.platformLinesSeen()).isEqualTo(ParityComparison.PLATFORM_LINES);
        assertThat(boot.newProblems().stream().filter(k -> !allowed(OFFICIAL_VS_ERIS, k)))
                .as("new WARN/ERROR in the Eris boot")
                .isEmpty();
        assertThat(boot.extra().stream().filter(k -> !allowed(OFFICIAL_VS_ERIS, k)))
                .as("extra lines in the Eris boot")
                .isEmpty();
        assertThat(boot.missing().stream().filter(k -> !allowed(OFFICIAL_VS_ERIS, k)))
                .as("lines the Eris boot lost")
                .isEmpty();

        // After boot (join, soak, shutdown): no WARN/ERROR in Eris that official never logged.
        Set<String> officialSeen = new TreeSet<>(officialAll);
        assertThat(
                        erisAfter.stream()
                                .filter(k -> !officialSeen.contains(k))
                                .filter(k -> !allowed(OFFICIAL_VS_ERIS, k)))
                .as("WARN/ERROR after boot in Eris but never in official")
                .isEmpty();

        // Mixin: the platform Mixin applied and nothing Mixin-related failed anywhere.
        assertThat(eris.answers().get(0)).contains("MinecraftServerMixin");
        // The command-node census (ADR-014, A.8.5): recorded in the report, not asserted as N of N,
        // because a mod may legitimately register a custom node subclass.
        assertThat(eris.answers().get(0)).contains("CommandsMixin").contains("command nodes:");
        System.out.println("ATM10 /eris status: " + eris.answers().get(0));
        for (Run run : List.of(eris, plugin)) {
            assertThat(run.lines().stream().filter(l -> StressTest.MIXIN_FAILURE.matcher(l).find()))
                    .as("Mixin failure signatures")
                    .isEmpty();
            assertThat(
                            LogParser.parse(run.lines()).stream()
                                    .filter(LogEntry::isWarnOrWorse)
                                    .filter(StressTest::involvesEris)
                                    .map(LogNormalizer::key))
                    .as("WARN/ERROR involving Eris")
                    .isEmpty();
        }

        // Vanilla-protocol join: Eris must answer exactly like official NeoForge, whether that
        // is a join or a refusal (ATM10 requires its mods on the client).
        assertThat(eris.join().joined())
                .as("join parity: eris")
                .isEqualTo(official.join().joined());
        assertThat(eris.join().disconnectReason())
                .as("join parity: reason")
                .isEqualTo(official.join().disconnectReason());
        assertThat(plugin.join().joined())
                .as("join parity: plugin run")
                .isEqualTo(official.join().joined());

        // F4: the plugin run is the plain Eris run plus the plugin's own lines only.
        assertThat(plugin.answers().get(0)).contains("Hello, ");
        assertThat(plugin.answers().get(1)).contains("Hello 1.0.0 [ENABLED]");
        assertThat(pluginBoot.newProblems()).as("new WARN/ERROR with the plugin").isEmpty();
        assertThat(pluginBoot.missing()).as("lines the plugin run lost").isEmpty();
        assertThat(pluginBoot.extra())
                .as("extra lines must all be the plugin's own")
                .allSatisfy(line ->
                        assertThat(
                                        PluginAcceptanceTest.PLUGIN_LINES.stream()
                                                .anyMatch(p -> p.matcher(line).matches()))
                                .as(line)
                                .isTrue());
        Set<String> erisSeen = new TreeSet<>(erisAll);
        assertThat(pluginAfter.stream().filter(k -> !erisSeen.contains(k)))
                .as("WARN/ERROR after boot with the plugin but never without it")
                .isEmpty();

        // MSPT during the soak is a sanity check here, not a comparison: the spread between two
        // runs of the same server (about 0.1 ms) is larger than the spread inside one run, so a
        // one-run-each comparison would be a flaky test. The budget against official NeoForge is
        // gated by Atm10PerfTest over interleaved rounds.
        for (Run run : List.of(official, eris, plugin)) {
            List<Double> samples = run.soakMspt();
            assertThat(samples).as(run.mode() + " soak samples").isNotEmpty();
            assertThat(samples)
                    .as(run.mode() + " soak MSPT: every sample far below the 50 ms tick")
                    .allSatisfy(ms -> assertThat(ms).isLessThan(MAX_SOAK_MSPT));
            int third = Math.max(1, samples.size() / 3);
            double early = Stats.of(samples.subList(0, third)).mean();
            double late = Stats.of(samples.subList(samples.size() - third, samples.size())).mean();
            assertThat(late)
                    .as(
                            run.mode() + " soak MSPT must not drift upward (first third %.3f ms)",
                            early)
                    .isLessThanOrEqualTo(early + Math.max(MAX_DRIFT_MS, MAX_DRIFT_RATIO * early));
        }
    }

    /** An idle server must stay far below the 50 ms tick budget. */
    private static final double MAX_SOAK_MSPT = 25.0;

    /** Allowed rise from the first to the last third of the soak: the larger of the two. */
    private static final double MAX_DRIFT_MS = 0.5;

    private static final double MAX_DRIFT_RATIO = 0.5;

    private static List<String> problems(List<LogEntry> entries) {
        return entries.stream()
                .filter(LogEntry::isWarnOrWorse)
                .map(e -> LogNormalizer.key(e, LogNormalizer.Profile.MODPACK))
                .filter(k -> !k.isEmpty())
                .toList();
    }

    private static List<String> keys(List<LogEntry> first, List<LogEntry> second) {
        List<String> all = new ArrayList<>();
        first.stream()
                .map(e -> LogNormalizer.key(e, LogNormalizer.Profile.MODPACK))
                .forEach(all::add);
        second.stream()
                .map(e -> LogNormalizer.key(e, LogNormalizer.Profile.MODPACK))
                .forEach(all::add);
        return all;
    }

    private static String report(
            Duration soak,
            Duration every,
            Run official,
            Run eris,
            Run plugin,
            ParityComparison boot,
            ParityComparison pluginBoot) {
        StringBuilder out = new StringBuilder("# ATM10 run (generated by Atm10Test)\n\n");
        out.append("Soak ")
                .append(soak.toMinutes())
                .append(" min per run, one `neoforge tps` sample every ")
                .append(every.toSeconds())
                .append(" s.\n\n| Run | Boot (s) | Idle MSPT (ms) | Soak MSPT (ms) | Join |\n")
                .append("|---|---|---|---|---|\n");
        for (Run run : List.of(official, eris, plugin)) {
            String name =
                    run == official ? "official" : run == eris ? "eris" : "eris + hello plugin";
            out.append(
                    String.format(
                            Locale.ROOT,
                            "| %s | %.1f | %s | %s | %s |%n",
                            name,
                            run.bootTime().toMillis() / 1000.0,
                            Stats.of(run.idleMspt()),
                            run.soakMspt().isEmpty() ? "-" : Stats.of(run.soakMspt()),
                            run.join().joined()
                                    ? "joined"
                                    : "refused: " + run.join().disconnectReason()));
        }
        out.append("\nEris boot vs official: extra ")
                .append(boot.extra().size())
                .append(", missing ")
                .append(boot.missing().size())
                .append(", new problems ")
                .append(boot.newProblems().size())
                .append('\n');
        boot.extra().forEach(k -> out.append("- extra: ").append(oneLine(k)).append('\n'));
        boot.missing().forEach(k -> out.append("- missing: ").append(oneLine(k)).append('\n'));
        out.append("\nPlugin boot vs Eris boot: extra ")
                .append(pluginBoot.extra().size())
                .append(", missing ")
                .append(pluginBoot.missing().size())
                .append('\n');
        return out.toString();
    }

    private static String oneLine(String key) {
        return key.replace('\n', ' ');
    }
}
