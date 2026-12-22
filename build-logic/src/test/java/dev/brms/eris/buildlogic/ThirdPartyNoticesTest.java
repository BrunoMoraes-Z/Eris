// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.buildlogic;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ThirdPartyNoticesTest {

    @TempDir
    Path dir;

    private final byte[] gson = jar(Map.of("com/google/gson/Gson.class", new byte[0]));
    private final byte[] spark = jar(Map.of("me/lucko/spark/Spark.class", new byte[0]));

    private final Map<String, byte[]> binding = new LinkedHashMap<>(Map.of(
            "dev/brms/eris/Binding.class", new byte[0],
            "eris-gate-stubs/org/spigotmc/SpigotConfig.class", new byte[0],
            "io/papermc/paper/Resolver.class", new byte[0]));

    private final Set<String> compiled = Set.of(
            "dev/brms/eris/Main.class",
            "dev/brms/eris/Binding.class",
            "org/spigotmc/SpigotConfig.class");

    private String notices() {
        return "Everything\n----------\n"
                + "Licence: MIT\n"
                + "File: gson-2.10.1.jar\n"
                + "File: eris-spark.jar sha256:" + sha256(spark) + "\n"
                + "Class: io/papermc/paper/Resolver.class\n"
                + "Licence-Text: licenses/Apache-2.0.txt\n";
    }

    private List<String> check(String notices, Map<String, byte[]> extraPlatform, Map<String, byte[]> extraOuter)
            throws IOException {
        Map<String, byte[]> platform = new LinkedHashMap<>();
        platform.put("eris/plugin-layer/gson-2.10.1.jar", gson);
        platform.put("eris/plugin-layer/eris-paper-binding-0.1.0-SNAPSHOT.jar", jar(binding));
        platform.putAll(extraPlatform);
        Map<String, byte[]> outer = new LinkedHashMap<>();
        outer.put("dev/brms/eris/Main.class", new byte[0]);
        outer.put("eris-platform.jar", jar(platform));
        outer.put("eris-spark.jar", spark);
        outer.put("LICENSE", text("GPL"));
        outer.put("licenses/Apache-2.0.txt", text("Apache"));
        outer.put(ThirdPartyNotices.NOTICES, notices.getBytes(StandardCharsets.UTF_8));
        outer.putAll(extraOuter);
        return ThirdPartyNotices.check(Files.write(dir.resolve("eris.jar"), jar(outer)), compiled);
    }

    @Test
    void acceptsAJarWhoseNoticesMatch() throws IOException {
        assertThat(check(notices(), Map.of(), Map.of())).isEmpty();
    }

    @Test
    void failsOnANestedJarWithoutAnEntry() throws IOException {
        assertThat(check(notices(), Map.of("eris/plugin-layer/new-1.0.jar", jar(Map.of())), Map.of()))
                .singleElement().asString().contains("new-1.0.jar");
    }

    @Test
    void failsOnAJarInsideAThirdPartyJar() throws IOException {
        byte[] shading = jar(Map.of("META-INF/jarjar/inner-1.jar", jar(Map.of())));
        assertThat(check(notices() + "File: outer-1.jar\n", Map.of("outer-1.jar", shading), Map.of()))
                .singleElement().asString().contains("inner-1.jar");
    }

    @Test
    void failsOnAStaleEntry() throws IOException {
        assertThat(check(notices() + "File: gone-1.jar\nClass: gone/Gone.class\n", Map.of(), Map.of()))
                .hasSize(2)
                .allMatch(problem -> problem.startsWith("Stale entry"));
    }

    @Test
    void failsOnAnotherVersionOfAListedJar() throws IOException {
        assertThat(check(notices().replace("2.10.1", "2.10.0"), Map.of(), Map.of()))
                .anyMatch(problem -> problem.contains("gson-2.10.1.jar"))
                .anyMatch(problem -> problem.contains("gson-2.10.0.jar"));
    }

    @Test
    void failsOnChangedContentUnderAPinnedOrUnpinnedName() throws IOException {
        assertThat(check(notices().replace(sha256(spark), "0".repeat(64)), Map.of(), Map.of()))
                .singleElement().asString().contains("eris-spark.jar is not the file");
        assertThat(check(notices().replace(" sha256:" + sha256(spark), ""), Map.of(), Map.of()))
                .singleElement().asString().contains("needs a sha256");
    }

    @Test
    void failsOnForeignContentInAFirstPartyJar() throws IOException {
        Map<String, byte[]> loose = Map.of("com/example/Lib.class", new byte[0], "com/example/lib.properties", new byte[0]);
        assertThat(check(notices(), Map.of(), loose))
                .hasSize(2)
                .anyMatch(problem -> problem.contains("Lib.class"))
                .anyMatch(problem -> problem.contains("lib.properties"));
    }

    @Test
    void failsOnAForeignResourceInANestedFirstPartyJar() throws IOException {
        binding.put("native/lib.so", new byte[0]);
        assertThat(check(notices(), Map.of(), Map.of()))
                .singleElement().asString().contains("native/lib.so").contains("paper-binding");
    }

    @Test
    void failsOnAMissingLicenceText() throws IOException {
        assertThat(check(notices() + "Licence-Text: licenses/None.txt\n", Map.of(), Map.of()))
                .singleElement().asString().contains("licenses/None.txt");
    }

    @Test
    void failsOnAMalformedMarkerLine() throws IOException {
        for (String line : List.of(
                "Licence-Text: licenses/Apache-2.0.txt ", "File: ", "File:", "Licence-text: a.txt", "  Class: a/B.class")) {
            assertThat(check(notices() + line + "\n", Map.of(), Map.of()))
                    .as(line)
                    .singleElement()
                    .asString()
                    .startsWith("Malformed line");
        }
    }

    @Test
    void failsOnAnEmptyLicenceText() throws IOException {
        assertThat(check(notices(), Map.of(), Map.of("licenses/Apache-2.0.txt", text(" \n"))))
                .singleElement().asString().contains("licenses/Apache-2.0.txt is empty");
        assertThat(check(notices(), Map.of(), Map.of("LICENSE", new byte[0])))
                .singleElement().asString().contains("LICENSE is empty");
    }

    @Test
    void failsOnAnEntryWithoutALicence() throws IOException {
        byte[] extra = jar(Map.of());
        assertThat(check(
                        notices() + "Other\n-----\nFile: other-1.jar\nLicence: \n",
                        Map.of("other-1.jar", extra),
                        Map.of()))
                .singleElement().asString().contains("other-1.jar states no Licence:");
    }

    @Test
    void failsOnDifferentFilesOfTheSameName() throws IOException {
        byte[] other = jar(Map.of("com/google/gson/Other.class", new byte[0]));
        assertThat(check(notices(), Map.of("elsewhere/gson-2.10.1.jar", other), Map.of()))
                .singleElement().asString().contains("different files named gson-2.10.1.jar");
    }

    @Test
    void failsOnAClassInAnErisPackageThatTheBuildDidNotCompile() throws IOException {
        binding.put("dev/brms/eris/shaded/Lib.class", new byte[0]);
        binding.put("eris-gate-stubs/org/bukkit/Extra.class", new byte[0]);
        assertThat(check(notices(), Map.of(), Map.of()))
                .hasSize(2)
                .allMatch(problem -> problem.contains("did not compile"));
    }

    private static byte[] text(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] jar(Map<String, byte[]> entries) {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            for (var entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        return bytes.toByteArray();
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}
