// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.compat;

import static dev.brms.eris.mc1211.paper.compat.CompatJars.MINECRAFT;
import static dev.brms.eris.mc1211.paper.compat.CompatJars.clazz;
import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.mc1211.paper.PaperPluginBinding;
import dev.brms.eris.mc1211.paper.PaperYaml;
import dev.brms.eris.plugin.compat.CompatDecisions;
import dev.brms.eris.plugin.compat.CompatPolicy;
import dev.brms.eris.plugin.compat.CompatPolicy.ScanResult;
import dev.brms.eris.plugin.compat.CompatSettings;
import dev.brms.eris.plugin.loader.ClassReadLimits;
import dev.brms.eris.plugin.loader.NmsGrants;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** ADR-036 Amendment D: read limits, damaged entries and failures of the scan. */
class CompatReadLimitTest {

    @TempDir Path root;

    private final List<String> warnings = new ArrayList<>();

    private CompatScanner scanner(int entryBytes, long jarBytes) {
        return new CompatScanner(
                root.resolve("cache"),
                warnings::add,
                () -> new ClassReadLimits(entryBytes, jarBytes));
    }

    private Path plugin(Map<String, byte[]> entries) throws IOException {
        return CompatJars.jar(root.resolve("plugins/p.jar"), "P", "p.M", "1", entries);
    }

    @Test
    void anOversizedEntryMeansNotScannedEvenAfterAHit() throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("p/M.class", clazz("p/M", MINECRAFT));
        entries.put("p/Big.class", new byte[5000]);
        Path jar = plugin(entries);

        ScanResult result = scanner(4096, 1 << 20).scan(jar, "a");

        assertThat(result.grant()).isFalse();
        assertThat(warnings).singleElement().asString().contains("p/Big.class");
        assertThat(root.resolve("cache")).doesNotExist();
    }

    @Test
    void theClassBytesOfAJarAreLimitedInTotal() throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("p/M.class", clazz("p/M", MINECRAFT));
        for (int i = 0; i < 5; i++) {
            entries.put("p/B" + i + ".class", new byte[3000]);
        }

        ScanResult result = scanner(4096, 10_000).scan(plugin(entries), "a");

        assertThat(result.grant()).isFalse();
        assertThat(warnings).singleElement().asString().contains("in total");
    }

    @Test
    void theDefaultLimitStopsARealBomb() throws IOException {
        Path jar = plugin(Map.of("p/Big.class", new byte[ClassReadLimits.ENTRY_BYTES + 1]));
        CompatScanner scanner = new CompatScanner(null, warnings::add);

        assertThat(scanner.scan(jar, null).grant()).isFalse();
        assertThat(warnings).hasSize(1);
    }

    @Test
    void aDamagedEntryIsSkippedAndEarlierHitsAreKept() throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("p/M.class", clazz("p/M", MINECRAFT));
        entries.put("p/Junk.class", "not a class file".getBytes(StandardCharsets.UTF_8));
        entries.put("p/N.class", clazz("p/N", "net/minecraft/world/level/Level"));

        ScanResult result = scanner(4096, 1 << 20).scan(plugin(entries), "a");

        assertThat(result.grant()).isTrue();
        assertThat(result.signals()).anyMatch(s -> s.contains("world.level.Level"));
        assertThat(warnings).singleElement().asString().contains("p/Junk.class");
        assertThat(root.resolve("cache")).doesNotExist();
    }

    @Test
    void aCorruptEntryKeepsTheEarlierGrantAndWarnsThroughTheBinding() throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("p/M.class", clazz("p/M", MINECRAFT));
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 3000; i++) {
            text.append(i * 7919 % 1000).append("abc");
        }
        entries.put("z/Bad.class", text.toString().getBytes(StandardCharsets.UTF_8));
        Path jar = plugin(entries);
        // Overwrite the start of the compressed data: an invalid deflate block.
        byte[] bytes = Files.readAllBytes(jar);
        int at = new String(bytes, StandardCharsets.ISO_8859_1).indexOf("z/Bad.class") + 11;
        for (int i = 0; i < 60; i++) {
            bytes[at + i] = (byte) 0xFF;
        }
        Files.write(jar, bytes);
        CompatJars.Log log = new CompatJars.Log();
        CompatSettings auto =
                new CompatSettings(
                        true,
                        NmsGrants.none(),
                        NmsGrants.none(),
                        true,
                        NmsGrants.none(),
                        NmsGrants.none());

        CompatDecisions decisions = new PaperPluginBinding().compat(jar.getParent(), auto, log);

        assertThat(decisions.nms("P")).isTrue();
        assertThat(log.at("WARNING"))
                .singleElement()
                .asString()
                .contains("z/Bad.class")
                .contains("ZipException");
    }

    @Test
    void aJarThatIsNotAZipIsWarned() throws IOException {
        Path jar = root.resolve("broken.jar");
        Files.writeString(jar, "nope");

        assertThat(scanner(4096, 1 << 20).scan(jar, "a").grant()).isFalse();
        assertThat(warnings).hasSize(1);
    }

    @Test
    void anErrorInOneJarLeavesTheOthersTheirDecisions() throws IOException {
        Path plugins = root.resolve("plugins");
        CompatJars.jar(plugins.resolve("a.jar"), "Boom", "p.M", "1", Map.of());
        CompatJars.jar(plugins.resolve("b.jar"), "Good", "p.M", "1", Map.of());
        CompatPolicy.Scanner stub =
                (jar, sha) -> {
                    if (jar.getFileName().toString().equals("a.jar")) {
                        throw new StackOverflowError(
                                "stub"); // an OOM would abort, not fail, the test
                    }
                    return new ScanResult(true, List.of("x"));
                };
        CompatJars.Log log = new CompatJars.Log();
        CompatSettings settings =
                new CompatSettings(
                        true,
                        NmsGrants.none(),
                        NmsGrants.none(),
                        true,
                        NmsGrants.parse(List.of("Boom")),
                        NmsGrants.none());

        CompatDecisions decisions =
                CompatLoader.decide(plugins, settings, PaperYaml.parser(), null, stub, log);

        assertThat(decisions.nms("Good")).isTrue();
        assertThat(decisions.nms("Boom")).isFalse();
        assertThat(decisions.identity("Boom")).isTrue(); // the force list still applies
        assertThat(log.at("WARNING")).singleElement().asString().contains("a.jar");
    }
}
