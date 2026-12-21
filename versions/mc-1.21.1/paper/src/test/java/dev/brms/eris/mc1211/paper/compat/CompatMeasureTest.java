// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.compat;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.compat.CompatPolicy.ScanResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Opt-in measurement (ADR-036 T3): hash and raw scan time and verdict of every pinned jar in {@code
 * local/cache/service-plugins}. Run with {@code ERIS_COMPAT_MEASURE=1}; the table goes to {@code
 * build/compat-measure.txt}. Not a pass/fail test of the numbers.
 */
class CompatMeasureTest {

    @Test
    void measurePinnedJars() throws IOException {
        Assumptions.assumeTrue(System.getenv("ERIS_COMPAT_MEASURE") != null);
        Path cache = Path.of(System.getProperty("eris.servicePluginCache"));
        List<String> rows = new ArrayList<>();
        rows.add(
                "jar | MB | sha256 ms | scan ms (cold) | scan ms/MB | scan again ms | raw verdict | signals");
        try (var jars = Files.list(cache)) {
            for (Path jar : jars.filter(p -> p.toString().endsWith(".jar")).sorted().toList()) {
                double mb = Files.size(jar) / 1_048_576.0;
                long t0 = System.nanoTime();
                CompatLoader.sha256(jar);
                long t1 = System.nanoTime();
                ScanResult result = CompatScanner.scanJar(jar);
                long t2 = System.nanoTime();
                CompatScanner.scanJar(jar);
                long t3 = System.nanoTime();
                rows.add(
                        String.format(
                                "%s | %.1f | %d | %d | %.0f | %d | %s | %s",
                                jar.getFileName(),
                                mb,
                                (t1 - t0) / 1_000_000,
                                (t2 - t1) / 1_000_000,
                                (t2 - t1) / 1_000_000 / mb,
                                (t3 - t2) / 1_000_000,
                                result.grant() ? "GRANT" : "none",
                                result.signals()));
            }
        }
        rows.add("-- fixture plugins (raw scan verdict)");
        for (String fixture :
                System.getProperty("eris.fixtureJars").split(java.io.File.pathSeparator)) {
            Path jar = Path.of(fixture);
            if (jar.toString().endsWith(".jar")) {
                ScanResult r = CompatScanner.scanJar(jar);
                rows.add(
                        jar.getFileName()
                                + " | "
                                + (r.grant() ? "GRANT" : "none")
                                + " | "
                                + r.signals());
            }
        }
        Path out = Path.of("build", "compat-measure.txt");
        Files.createDirectories(out.getParent());
        Files.write(out, rows);
        assertThat(rows).hasSizeGreaterThan(1);
    }
}
