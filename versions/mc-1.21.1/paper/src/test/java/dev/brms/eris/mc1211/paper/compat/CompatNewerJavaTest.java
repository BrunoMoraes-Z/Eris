// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.compat;

import static dev.brms.eris.mc1211.paper.compat.CompatJars.MINECRAFT;
import static dev.brms.eris.mc1211.paper.compat.CompatJars.clazz;
import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.mc1211.paper.PaperYaml;
import dev.brms.eris.plugin.compat.CompatPolicy.ScanResult;
import dev.brms.eris.plugin.compat.CompatSettings;
import dev.brms.eris.plugin.loader.ClassReadLimits;
import dev.brms.eris.plugin.loader.NmsGrants;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** ADR-036 Amendment E: classes compiled for a Java newer than the running one. */
class CompatNewerJavaTest {

    private static final int RUNNING = Runtime.version().feature();

    @TempDir Path root;

    private final List<String> warnings = new ArrayList<>();

    private static byte[] compiledFor(int java, byte[] bytes) {
        int major = java + 44;
        bytes[6] = (byte) (major >> 8);
        bytes[7] = (byte) major;
        return bytes;
    }

    private CompatScanner scanner(int java) {
        return new CompatScanner(root.resolve("cache"), warnings::add, ClassReadLimits::new, java);
    }

    @Test
    void newerClassesAreSkippedSilentlyAndTheResultIsCached() throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("p/M.class", clazz("p/M", null));
        // Far beyond what the bytecode reader parses, and just beyond the running Java.
        entries.put("p/Far.class", compiledFor(RUNNING + 30, clazz("p/Far", MINECRAFT)));
        entries.put("p/Next.class", compiledFor(RUNNING + 1, clazz("p/Next", MINECRAFT)));
        Path jar = CompatJars.jar(root.resolve("p.jar"), "P", "p.M", "1", entries);

        ScanResult result = scanner(RUNNING).scan(jar, "a");

        assertThat(result.grant()).isFalse();
        assertThat(warnings).isEmpty();
        assertThat(root.resolve("cache/a-" + CompatScanner.VERSION + ".properties")).exists();
    }

    @Test
    void theOtherClassesStillCount() throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("p/New.class", compiledFor(RUNNING + 30, clazz("p/New", null)));
        entries.put("p/M.class", clazz("p/M", MINECRAFT));
        Path jar = CompatJars.jar(root.resolve("p.jar"), "P", "p.M", "1", entries);

        assertThat(scanner(RUNNING).scan(jar, "a").grant()).isTrue();
        assertThat(warnings).isEmpty();
    }

    @Test
    void versionedEntriesCountUpToTheRunningJava() throws IOException {
        Map<String, byte[]> entries =
                Map.of("META-INF/versions/25/p/M.class", clazz("p/M", MINECRAFT));
        Path jar = CompatJars.jar(root.resolve("p.jar"), "P", "p.M", "1", entries);

        assertThat(scanner(21).scan(jar, "a").grant()).isFalse();
        assertThat(scanner(25).scan(jar, "a").grant()).isTrue();
    }

    @Test
    void aCachedResultDoesNotOutliveTheJavaThatMadeIt() throws IOException {
        Map<String, byte[]> entries =
                Map.of("p/M.class", compiledFor(RUNNING + 1, clazz("p/M", MINECRAFT)));
        Path jar = CompatJars.jar(root.resolve("p.jar"), "P", "p.M", "1", entries);
        assertThat(scanner(RUNNING).scan(jar, "a").grant()).isFalse();

        assertThat(scanner(RUNNING + 1).scan(jar, "a").grant()).isTrue();
        assertThat(warnings).isEmpty();
    }

    @Test
    void aMainClassForANewerJavaWarnsOnceOnEveryStartAndSaysWhichJava() throws IOException {
        Path plugins = root.resolve("plugins");
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("p/M.class", compiledFor(RUNNING + 4, clazz("p/M", null)));
        entries.put("p/N.class", compiledFor(RUNNING + 4, clazz("p/N", null)));
        CompatJars.jar(plugins.resolve("p.jar"), "P", "p.M", "1", entries);
        // A list decides without a scan: the warning does not depend on one.
        CompatSettings settings =
                new CompatSettings(
                        true,
                        NmsGrants.parse(List.of("P")),
                        NmsGrants.none(),
                        true,
                        NmsGrants.none(),
                        NmsGrants.none());

        for (int start = 0; start < 2; start++) {
            CompatJars.Log log = new CompatJars.Log();
            CompatLoader.decide(
                    plugins,
                    settings,
                    PaperYaml.parser(),
                    null,
                    new CompatScanner(root.resolve("cache"), warnings::add),
                    log);

            assertThat(log.at("WARNING"))
                    .singleElement()
                    .asString()
                    .contains("Plugin P 1 cannot load")
                    .contains("needs Java " + (RUNNING + 4))
                    .contains("runs Java " + RUNNING);
        }
        assertThat(warnings).isEmpty();
    }
}
