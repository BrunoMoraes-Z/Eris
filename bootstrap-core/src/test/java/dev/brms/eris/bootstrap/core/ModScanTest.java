// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

class ModScanTest {

    /**
     * In-memory folder: jar name (a nested jar is {@code outer!inner}) to entry name to text; a
     * null map simulates a bad zip, a text longer than the cap an oversized entry.
     */
    private static final class Folder implements ModsFolder {
        final Map<String, Map<String, String>> jars = new TreeMap<>();

        Folder jar(String name, String entry, String text) {
            jars.computeIfAbsent(name, n -> new TreeMap<>()).put(entry, text);
            return this;
        }

        Folder broken(String name) {
            jars.put(name, null);
            return this;
        }

        @Override
        public List<String> jarNames() {
            return jars.keySet().stream().filter(n -> !n.contains("!")).toList();
        }

        @Override
        public Optional<String> readText(String jarName, List<String> nested, String entry)
                throws IOException {
            String key = jarName + (nested.isEmpty() ? "" : "!" + String.join("!", nested));
            if (!jars.containsKey(key)) {
                return Optional.empty();
            }
            Map<String, String> content = jars.get(key);
            if (content == null) {
                throw new IOException("zip END header not found");
            }
            String text = content.get(entry);
            if (text != null && text.length() > MAX_ENTRY_BYTES) {
                throw new IOException(entry + " is larger than " + MAX_ENTRY_BYTES + " bytes");
            }
            return Optional.ofNullable(text);
        }
    }

    private static final String SPARK =
            "modLoader=\"javafml\"\n[[mods]]\nmodId=\"spark\"\nversion=\"1.10.124\"\n";

    @Test
    void findsTheModByContentUnderAnyFileName() {
        Folder folder = new Folder().jar("foo.jar", "META-INF/neoforge.mods.toml", SPARK);

        assertThat(ModScan.find(folder, "spark"))
                .isEqualTo(new ModScan.Result.Found("foo.jar", "1.10.124"));
    }

    @Test
    void readsTheLegacyDescriptorName() {
        Folder folder = new Folder().jar("a.jar", "META-INF/mods.toml", SPARK);

        assertThat(ModScan.find(folder, "spark")).isInstanceOf(ModScan.Result.Found.class);
    }

    @Test
    void aFileNamedSparkWithoutTheModIdDoesNotCount() {
        Folder folder =
                new Folder()
                        .jar(
                                "spark-1.10.124-neoforge.jar",
                                "META-INF/neoforge.mods.toml",
                                "[[mods]]\nmodId=\"notspark\"\ndisplayName=\"modId = spark\"\n");

        assertThat(ModScan.find(folder, "spark")).isInstanceOf(ModScan.Result.NotFound.class);
    }

    @Test
    void findsTheIdInASecondModsTableAndWithSingleQuotesAndComments() {
        String toml =
                "[[mods]]\nmodId = \"first\" # not spark\nversion='1'\n\n"
                        + "[[dependencies.first]]\nmodId=\"spark\"\n\n"
                        + "[[mods]]\n  modId   =   'spark'   \nversion = \"2.0\"\n";
        Folder folder = new Folder().jar("pack.jar", "META-INF/neoforge.mods.toml", toml);

        assertThat(ModScan.find(folder, "spark"))
                .isEqualTo(new ModScan.Result.Found("pack.jar", "2.0"));
    }

    @Test
    void aDependencyOnSparkIsNotTheModSpark() {
        String toml = "[[mods]]\nmodId=\"x\"\n[[dependencies.x]]\nmodId=\"spark\"\n";
        Folder folder = new Folder().jar("x.jar", "META-INF/neoforge.mods.toml", toml);

        assertThat(ModScan.find(folder, "spark")).isInstanceOf(ModScan.Result.NotFound.class);
    }

    @Test
    void aPlaceholderVersionComesFromTheManifest() {
        Folder folder =
                new Folder()
                        .jar(
                                "s.jar",
                                "META-INF/neoforge.mods.toml",
                                "[[mods]]\nmodId=\"spark\"\nversion=\"${file.jarVersion}\"\n")
                        .jar(
                                "s.jar",
                                "META-INF/MANIFEST.MF",
                                "Manifest-Version: 1.0\nImplementation-Version: 9.9\n");

        assertThat(ModScan.find(folder, "spark"))
                .isEqualTo(new ModScan.Result.Found("s.jar", "9.9"));
    }

    @Test
    void aUnreadableJarFailsTheScanUnlessAnotherJarProvesPresence() {
        Folder broken = new Folder().broken("bad.jar");
        assertThat(ModScan.find(broken, "spark")).isInstanceOf(ModScan.Result.Failed.class);

        Folder both =
                new Folder().broken("a-bad.jar").jar("z.jar", "META-INF/neoforge.mods.toml", SPARK);
        assertThat(ModScan.find(both, "spark")).isInstanceOf(ModScan.Result.Found.class);
    }

    @Test
    void anEmptyFolderHasNoMod() {
        assertThat(ModScan.find(new Folder(), "spark")).isInstanceOf(ModScan.Result.NotFound.class);
    }

    @Test
    void aMalformedDescriptorDoesNotMatch() {
        Folder folder =
                new Folder().jar("m.jar", "META-INF/neoforge.mods.toml", "\u0000\u0001 [[ mods");

        assertThat(ModScan.find(folder, "spark")).isInstanceOf(ModScan.Result.NotFound.class);
    }

    @Test
    void aSparkNestedThroughJarInJarIsFound() {
        Folder folder =
                new Folder()
                        .jar(
                                "bigmod.jar",
                                "META-INF/jarjar/metadata.json",
                                "{\"jars\":[{\"identifier\":{\"group\":\"me.lucko\",\"artifact\":\"spark\"},"
                                        + "\"path\":\"META-INF/jarjar/spark.jar\"}]}")
                        .jar(
                                "bigmod.jar",
                                "META-INF/neoforge.mods.toml",
                                "[[mods]]\nmodId=\"bigmod\"\n")
                        .jar(
                                "bigmod.jar!META-INF/jarjar/spark.jar",
                                "META-INF/neoforge.mods.toml",
                                SPARK);

        assertThat(ModScan.find(folder, "spark"))
                .isEqualTo(
                        new ModScan.Result.Found(
                                "bigmod.jar", "1.10.124 nested as META-INF/jarjar/spark.jar"));
    }

    @Test
    void aJarInJarTwoLevelsDeepIsFollowedAndAnotherIdIsNotFound() {
        Folder folder =
                new Folder()
                        .jar(
                                "m.jar",
                                "META-INF/jarjar/metadata.json",
                                "{\"jars\":[{\"path\":\"a.jar\"}]}")
                        .jar(
                                "m.jar!a.jar",
                                "META-INF/neoforge.mods.toml",
                                "[[mods]]\nmodId=\"a\"\n")
                        .jar(
                                "m.jar!a.jar",
                                "META-INF/jarjar/metadata.json",
                                "{\"jars\":[{\"path\":\"b.jar\"}]}")
                        .jar("m.jar!a.jar!b.jar", "META-INF/neoforge.mods.toml", SPARK);

        assertThat(ModScan.find(folder, "spark")).isInstanceOf(ModScan.Result.Found.class);
        assertThat(ModScan.find(folder, "other")).isInstanceOf(ModScan.Result.NotFound.class);
    }

    @Test
    void anOversizedDescriptorFailsTheScanInsteadOfCrashing() {
        Folder folder =
                new Folder()
                        .jar(
                                "huge.jar",
                                "META-INF/neoforge.mods.toml",
                                "#".repeat(ModsFolder.MAX_ENTRY_BYTES + 1));

        assertThat(ModScan.find(folder, "spark")).isInstanceOf(ModScan.Result.Failed.class);
    }

    @Test
    void anErrorFromThePortNeverEscapes() {
        ModsFolder exploding =
                new ModsFolder() {
                    @Override
                    public List<String> jarNames() {
                        return List.of("a.jar");
                    }

                    @Override
                    public Optional<String> readText(
                            String jar, List<String> nested, String entry) {
                        throw new OutOfMemoryError("boom");
                    }
                };

        assertThat(ModScan.find(exploding, "spark")).isInstanceOf(ModScan.Result.Failed.class);
    }

    @Test
    void multiLineStringsCannotFakeAModsTableOrAModId() {
        String toml =
                "[[mods]]\nmodId=\"real\"\ndescription='''\n[[mods]]\nmodId=\"spark\"\n'''\n"
                        + "[[dependencies.real]]\nnotes=\"\"\"\nmodId = 'spark'\n\"\"\"\nmodId=\"dep\"\n";
        Folder folder = new Folder().jar("x.jar", "META-INF/neoforge.mods.toml", toml);

        assertThat(ModScan.find(folder, "spark")).isInstanceOf(ModScan.Result.NotFound.class);
        assertThat(ModScan.modEntries(toml))
                .extracting(ModScan.ModEntry::modId)
                .containsExactly("real");
    }

    @Test
    void aRealModIdAfterAMultiLineStringIsStillFound() {
        String toml = "[[mods]]\ndescription=\"\"\"\nsome\ntext\n\"\"\"\nmodId=\"spark\"\n";
        Folder folder = new Folder().jar("x.jar", "META-INF/neoforge.mods.toml", toml);

        assertThat(ModScan.find(folder, "spark")).isInstanceOf(ModScan.Result.Found.class);
    }

    /**
     * A hostile jar: every nested jar lists 64 more, each reported as 64 MiB inflated. The scan
     * must stop at its budget (256 MiB, 128 jars) and not walk the 64 x 64 tree.
     */
    @Test
    void aJarInJarBombExceedsTheBudgetAndFailsQuickly() {
        int[] reads = {0};
        ModsFolder bomb =
                new ModsFolder() {
                    @Override
                    public List<String> jarNames() {
                        return List.of("bomb.jar");
                    }

                    @Override
                    public Optional<String> readText(
                            String jar, List<String> nested, String entry) {
                        return Optional.empty();
                    }

                    @Override
                    public Read readTexts(String jar, List<String> nested, List<String> entries) {
                        reads[0]++;
                        StringBuilder meta = new StringBuilder("{\"jars\":[");
                        for (int i = 0; i < 64; i++) {
                            meta.append(i > 0 ? "," : "")
                                    .append("{\"path\":\"n")
                                    .append(i)
                                    .append(".jar\"}");
                        }
                        meta.append("]}");
                        return new Read(
                                Map.of("META-INF/jarjar/metadata.json", meta.toString()),
                                nested.isEmpty() ? 0 : 64L * 1024 * 1024);
                    }
                };

        long start = System.nanoTime();
        ModScan.Result result = ModScan.find(bomb, "spark");
        long millis = (System.nanoTime() - start) / 1_000_000;

        assertThat(result).isInstanceOf(ModScan.Result.Failed.class);
        assertThat(((ModScan.Result.Failed) result).reason()).contains("budget");
        assertThat(reads[0]).as("jars opened before giving up").isLessThanOrEqualTo(6);
        assertThat(millis).as("time bound").isLessThan(1000);
    }

    @Test
    void theJarCountBudgetAlsoStopsAWideTree() {
        int[] reads = {0};
        ModsFolder wide =
                new ModsFolder() {
                    @Override
                    public List<String> jarNames() {
                        return List.of("a.jar", "b.jar", "c.jar");
                    }

                    @Override
                    public Optional<String> readText(
                            String jar, List<String> nested, String entry) {
                        return Optional.empty();
                    }

                    @Override
                    public Read readTexts(String jar, List<String> nested, List<String> entries) {
                        reads[0]++;
                        StringBuilder meta = new StringBuilder("{\"jars\":[");
                        for (int i = 0; i < 64; i++) {
                            meta.append(i > 0 ? "," : "")
                                    .append("{\"path\":\"n")
                                    .append(i)
                                    .append(".jar\"}");
                        }
                        meta.append("]}");
                        return new Read(
                                Map.of("META-INF/jarjar/metadata.json", meta.toString()), 0);
                    }
                };

        assertThat(ModScan.find(wide, "spark")).isInstanceOf(ModScan.Result.Failed.class);
        assertThat(reads[0]).isLessThanOrEqualTo(ModScan.MAX_NESTED_JARS + 3);
    }
}
