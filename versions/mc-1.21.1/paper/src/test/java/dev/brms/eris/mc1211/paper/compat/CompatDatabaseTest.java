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
import org.junit.jupiter.api.Test;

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
            assertThat(file).startsWith(entry.name()).endsWith("-" + entry.version() + ".jar");
            assertThat(entry.verified()).matches("\\d{4}-\\d{2}-\\d{2}");
            if (entry.identity()) {
                assertThat(entry.nms()).isNotEqualTo(Verdict.Nms.UNVERIFIED);
            }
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
                db.bySha256("d0e39d8bb2032e53a23ef9c9fc19bc2b8d0c08a130e28a77a9754089b4a1ccc3")
                        .orElseThrow();
        assertThat(skins.nms()).isEqualTo(Verdict.Nms.ON);
        assertThat(skins.identity()).isTrue();
        Verdict worldEdit =
                db.bySha256("75df26f120ff424e62cba3a6e41b3b4e496251d5613b3c55c5f35b96bd8fd57c")
                        .orElseThrow();
        assertThat(worldEdit.nms()).isEqualTo(Verdict.Nms.OFF);
        assertThat(worldEdit.identity()).isFalse();
        assertThat(db.knowsName("griefprevention")).isTrue();
        assertThat(db.entries().stream().filter(Entry::facadeSensitive).map(Entry::name).toList())
                .containsExactlyInAnyOrder(
                        "ProtocolLib", "SkinsRestorer", "GriefPrevention", "ChestShop");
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
