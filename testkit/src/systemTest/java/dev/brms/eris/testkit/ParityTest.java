// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.Boots.Boot;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The same prepared runtime booted three ways. Eris without plugins must be official NeoForge in
 * the logs: no new WARN or ERROR and, besides the platform's own three lines, no new INFO line.
 */
class ParityTest {

    @Test
    void erisLogsMatchOfficialNeoForge() throws Exception {
        Map<LaunchMode, Boot> boots = Boots.threeWay("parity", false, List.of(), List.of());
        Boot official = boots.get(LaunchMode.OFFICIAL);
        Boot eris = boots.get(LaunchMode.ERIS);
        Boot noPlatform = boots.get(LaunchMode.ERIS_NO_PLATFORM);

        assertThat(official.exitCode()).as("official exit code").isZero();
        assertThat(eris.exitCode()).as("eris exit code").isZero();
        assertThat(noPlatform.exitCode()).as("eris --eris-no-platform exit code").isZero();

        ParityComparison withPlatform =
                ParityComparison.compare(official.entries(), eris.entries(), true);
        assertThat(withPlatform.newProblems()).as("new WARN/ERROR with the platform").isEmpty();
        assertThat(withPlatform.platformLinesSeen())
                .as("the platform's allow-listed lines")
                .isEqualTo(ParityComparison.PLATFORM_LINES);
        assertThat(withPlatform.extra()).as("extra lines with the platform").isEmpty();
        assertThat(withPlatform.missing()).as("missing lines with the platform").isEmpty();

        ParityComparison without =
                ParityComparison.compare(official.entries(), noPlatform.entries(), false);
        assertThat(without.platformLinesSeen()).isZero();
        assertThat(without.extra()).as("extra lines with --eris-no-platform").isEmpty();
        assertThat(without.missing()).as("missing lines with --eris-no-platform").isEmpty();

        assertThat(eris.bootTime().minus(official.bootTime()))
                .as("boot time difference (single run, see perfTest for statistics)")
                .isLessThan(Duration.ofSeconds(5));
    }

    /**
     * ADR-021, profile (b): Eris with the bundled spark against official NeoForge with the same
     * pinned spark jar in {@code mods/} (and the config the bootstrap seeds, so both run spark with
     * the background profiler off). Only the spark discovery line, whose locator differs, and the
     * platform's three lines may differ; the strict profile (a) is {@link
     * #erisLogsMatchOfficialNeoForge}, where {@code eris.toml} switches spark off.
     */
    @Test
    void bundledSparkMatchesOfficialNeoForgeWithTheSameJarInMods() throws Exception {
        Path officialDir = TestEnvironment.newServer("parity-spark-official", Map.of());
        Files.createDirectories(officialDir.resolve("mods"));
        Files.copy(
                TestEnvironment.sparkJar(),
                officialDir.resolve("mods/spark-1.10.124-neoforge.jar"));
        Files.createDirectories(officialDir.resolve("config/spark"));
        Files.writeString(
                officialDir.resolve("config/spark/config.json"),
                "{\n  \"_header\": \"spark configuration file - https://spark.lucko.me/docs/Configuration\",\n"
                        + "  \"backgroundProfiler\": false\n}\n");
        TestEnvironment.warmUp(officialDir, LaunchMode.OFFICIAL, Boots.READY_TIMEOUT);
        Path erisDir = Boots.preparedSpark("parity-spark-eris");

        Boot official = Boots.boot(officialDir, LaunchMode.OFFICIAL, "official");
        Boot eris = Boots.boot(erisDir, LaunchMode.ERIS, "eris");

        assertThat(official.exitCode()).isZero();
        assertThat(eris.exitCode()).isZero();
        ParityComparison comparison =
                ParityComparison.compare(
                        official.entries(),
                        eris.entries(),
                        true,
                        LogNormalizer.Profile.STRICT,
                        true);
        assertThat(comparison.newProblems()).as("new WARN/ERROR").isEmpty();
        assertThat(comparison.platformLinesSeen()).isEqualTo(ParityComparison.PLATFORM_LINES);
        assertThat(comparison.sparkLinesSeen())
                .as("one spark discovery line per boot")
                .isEqualTo(2);
        assertThat(comparison.extra()).as("extra lines").isEmpty();
        assertThat(comparison.missing()).as("missing lines").isEmpty();
        assertThat(eris.lines())
                .as("the bootstrap said so")
                .contains("[Eris] INFO bundled spark 1.10.124 enabled");
    }

    /**
     * Moving an official NeoForge world to Eris (and back) changes the mod list stored in the
     * world, which NeoForge reports once. The report is printed so that it stays visible.
     */
    @Test
    void movingAWorldBetweenOfficialAndErisIsReportedByNeoForgeOnly() throws Exception {
        java.nio.file.Path dir = Boots.prepared("adopt", LaunchMode.OFFICIAL, false);
        Boot official = Boots.boot(dir, LaunchMode.OFFICIAL, "adopt-official");
        Boot eris = Boots.boot(dir, LaunchMode.ERIS, "adopt-eris");
        Boot back = Boots.boot(dir, LaunchMode.OFFICIAL, "adopt-back");
        ParityComparison toEris =
                ParityComparison.compare(official.entries(), eris.entries(), true);
        ParityComparison fromEris = ParityComparison.compare(eris.entries(), back.entries(), false);
        assertThat(toEris.newProblems()).as("official world booted by Eris").isEmpty();
        assertThat(toEris.extra()).isEmpty();
        assertThat(toEris.missing()).isEmpty();
        // The only report is NeoForge noting that the world remembers the eris mod; nothing else.
        assertThat(fromEris.newProblems())
                .singleElement()
                .asString()
                .contains("The following mods have version differences that were not resolved")
                .contains("eris (version")
                .contains("-> MISSING)");
    }
}
