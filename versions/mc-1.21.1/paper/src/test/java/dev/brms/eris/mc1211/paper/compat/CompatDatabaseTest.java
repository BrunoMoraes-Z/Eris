// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.compat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.mc1211.paper.compat.CompatDatabase.Entry;
import dev.brms.eris.plugin.compat.CompatPolicy.Verdict;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/** The guard test of ADR-036 item 3b: only jars the repository pins can be in the database. */
class CompatDatabaseTest {

    private static Properties pins() throws IOException {
        Properties p = new Properties();
        try (Reader in = Files.newBufferedReader(Path.of(System.getProperty("eris.servicePins")))) {
            p.load(in);
        }
        return p;
    }

    @Test
    void everyEntryMatchesAPinnedJar() throws IOException {
        CompatDatabase db = CompatDatabase.load();
        Properties pins = pins();
        assertThat(db.entries()).hasSize(11);
        Set<String> seen = new HashSet<>();
        for (Entry entry : db.entries()) {
            assertThat(seen.add(entry.sha256())).as("duplicate " + entry.name()).isTrue();
            String key =
                    pins.stringPropertyNames().stream()
                            .filter(k -> k.endsWith(".sha256"))
                            .filter(k -> pins.getProperty(k).equals(entry.sha256()))
                            .findFirst()
                            .orElse(null);
            assertThat(key)
                    .as(entry.name() + " must be pinned in service-plugins.properties")
                    .isNotNull();
            String file = pins.getProperty(key.replace(".sha256", ".file"));
            assertThat(file).endsWith("-" + entry.version() + ".jar");
            assertThat(entry.main()).isNotBlank();
            if (entry.assume()) {
                assertThat(entry.tested()).isEqualTo(entry.version());
            }
            assertThat(entry.verified()).matches("\\d{4}-\\d{2}-\\d{2}");
            if (entry.identity()) {
                assertThat(entry.nms()).isNotEqualTo(Verdict.Nms.UNVERIFIED);
            }
        }
    }

    /**
     * A6: name and main equal the pinned jar's plugin.yml. One test per entry, so that a jar that
     * is not cached skips only its own entry; CI fetches the jars and makes a missing one fail
     * ({@code ERIS_REQUIRE_SERVICE_PLUGINS=1}).
     */
    @TestFactory
    Stream<DynamicTest> everyEntryAgreesWithItsPinnedDescriptor() throws IOException {
        Properties pins = pins();
        return CompatDatabase.load().entries().stream()
                .map(entry ->
                        DynamicTest.dynamicTest(
                                entry.name() + " " + entry.version(),
                                () -> assertDescriptorAgrees(entry, pinnedFile(pins, entry))));
    }

    private static String pinnedFile(Properties pins, Entry entry) {
        return pins.stringPropertyNames().stream()
                .filter(k -> k.endsWith(".sha256"))
                .filter(k -> pins.getProperty(k).equals(entry.sha256()))
                .map(k -> pins.getProperty(k.replace(".sha256", ".file")))
                .findFirst()
                .orElseThrow();
    }

    private static void assertDescriptorAgrees(Entry entry, String file) throws IOException {
        Path jar = Path.of(System.getProperty("eris.servicePluginCache")).resolve(file);
        if (!Files.isRegularFile(jar)) {
            String missing =
                    file
                            + " is not in local/cache/service-plugins (run"
                            + " :test-plugins:fetchServicePlugins)";
            if (Boolean.getBoolean("eris.requireServicePlugins")) {
                throw new AssertionError(missing);
            }
            Assumptions.abort(missing);
        }
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(jar.toFile())) {
            var yml =
                    zip.getEntry("paper-plugin.yml") != null
                            ? zip.getEntry("paper-plugin.yml")
                            : zip.getEntry("plugin.yml");
            String text = new String(zip.getInputStream(yml).readAllBytes());
            assertThat(yamlValue(text, "main")).as(file + " main").isEqualTo(entry.main());
            assertThat(yamlValue(text, "name")).as(file + " name").isEqualTo(entry.name());
        }
    }

    private static String yamlValue(String yaml, String key) {
        Matcher m = Pattern.compile("(?m)^" + key + ":\\s*[\"']?([^\"'\\r\\n]+)").matcher(yaml);
        assertThat(m.find()).isTrue();
        return m.group(1).strip();
    }

    @Test
    void untilExceedsTestedAndNoTwoEntriesShareNameAndTested() throws IOException {
        Set<String> seen = new HashSet<>();
        for (Entry entry : CompatDatabase.load().entries()) {
            assertThat(seen.add(entry.name().toLowerCase() + "@" + entry.tested())).isTrue();
            if (entry.until() != null) {
                assertThat(CompatVersion.parse(entry.until()).orElseThrow())
                        .isGreaterThan(CompatVersion.parse(entry.tested()).orElseThrow());
            }
            if (!entry.assume()) {
                continue;
            }
            assertThat(CompatVersion.parse(entry.tested()))
                    .as(entry.name() + " tested parses")
                    .isPresent();
        }
    }

    @Test
    void everyEvidenceNamesAnExistingTestClass() throws IOException {
        Path sources = Path.of(System.getProperty("eris.testkitSources"));
        Pattern test = Pattern.compile("\\b[A-Z][A-Za-z0-9]*Test\\b");
        for (Entry entry : CompatDatabase.load().entries()) {
            Matcher m = test.matcher(entry.evidence());
            assertThat(m.find()).as(entry.name() + " evidence names a test class").isTrue();
            do {
                String name = m.group();
                try (var files = Files.walk(sources)) {
                    assertThat(
                                    files.anyMatch(
                                            f -> f.getFileName().toString().equals(name + ".java")))
                            .as(entry.name() + " evidence " + name + " exists")
                            .isTrue();
                }
            } while (m.find());
        }
    }

    @Test
    void theAdrVerdictsAreLoadedExactly() throws IOException {
        CompatDatabase db = CompatDatabase.load();
        Verdict skins =
                db.match(
                                id(
                                        "SkinsRestorer",
                                        "net.skinsrestorer.bukkit.SRBukkitBootstrap",
                                        "15.12.7",
                                        "d0e39d8bb2032e53a23ef9c9fc19bc2b8d0c08a130e28a77a9754089b4a1ccc3"))
                        .orElseThrow()
                        .verdict();
        assertThat(skins.nms()).isEqualTo(Verdict.Nms.ON);
        assertThat(skins.identity()).isTrue();
        Verdict worldEdit =
                db.match(
                                id(
                                        "WorldEdit",
                                        "com.sk89q.worldedit.bukkit.WorldEditPlugin",
                                        "7.3.9+6959-7adf70b",
                                        "75df26f120ff424e62cba3a6e41b3b4e496251d5613b3c55c5f35b96bd8fd57c"))
                        .orElseThrow()
                        .verdict();
        assertThat(worldEdit.nms()).isEqualTo(Verdict.Nms.OFF);
        assertThat(worldEdit.identity()).isFalse();
        // ADR-035 Amendment E: only ProtocolLib is told it runs on Spigot.
        assertThat(db.entries().stream().filter(Entry::spigotConfig).map(Entry::name).toList())
                .containsExactly("ProtocolLib");
        assertThat(db.knowsName("griefprevention")).isTrue();
        assertThat(db.entries().stream().filter(Entry::facadeSensitive).map(Entry::name).toList())
                .containsExactlyInAnyOrder("ProtocolLib", "SkinsRestorer");
    }

    private static dev.brms.eris.plugin.compat.CompatPolicy.PluginIdentity id(
            String name, String main, String version, String sha) {
        return new dev.brms.eris.plugin.compat.CompatPolicy.PluginIdentity(
                name, main, version, sha);
    }

    @Test
    void aMalformedFileIsRejected() {
        assertThatThrownBy(() -> CompatDatabase.parse("[[plugin]]\nsha256 = 1\n"))
                .isInstanceOf(IOException.class);
        assertThatThrownBy(() -> CompatDatabase.parse("[[plugin]]\nbogus = \"x\"\n"))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("unknown key");
        assertThatThrownBy(() -> CompatDatabase.parse("sha256 = \"x\"\n"))
                .isInstanceOf(IOException.class);
    }
}
