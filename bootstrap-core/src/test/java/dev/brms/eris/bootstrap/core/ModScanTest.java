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

    /** In-memory folder: jar name to entry name to text; a null jar map simulates a bad zip. */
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
            return List.copyOf(jars.keySet());
        }

        @Override
        public Optional<String> readText(String jarName, String entry) throws IOException {
            Map<String, String> content = jars.get(jarName);
            if (content == null) {
                throw new IOException("zip END header not found");
            }
            return Optional.ofNullable(content.get(entry));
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
}
