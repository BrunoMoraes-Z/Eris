// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.jar.JarFile;
import java.util.jar.JarInputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** The shipped jar agrees with itself about the platform version and carries the pinned spark. */
class DistributionContentsTest {

    @Test
    void platformVersionIsTheSameEverywhere() throws Exception {
        try (JarFile jar = new JarFile(TestEnvironment.erisJar().toFile())) {
            Properties props = new Properties();
            try (var in = jar.getInputStream(jar.getEntry("eris-platform.properties"))) {
                props.load(in);
            }
            byte[] platformBytes;
            try (var in = jar.getInputStream(jar.getEntry("eris-platform.jar"))) {
                platformBytes = in.readAllBytes();
            }
            String toml = null;
            try (JarInputStream platform =
                    new JarInputStream(new ByteArrayInputStream(platformBytes))) {
                var entry = platform.getNextJarEntry();
                while (entry != null) {
                    if (entry.getName().equals("META-INF/neoforge.mods.toml")) {
                        toml = new String(platform.readAllBytes(), StandardCharsets.UTF_8);
                        break;
                    }
                    entry = platform.getNextJarEntry();
                }
            }
            assertThat(toml).isNotNull();
            Matcher version = Pattern.compile("(?m)^version\\s*=\\s*\"([^\"]+)\"").matcher(toml);
            assertThat(version.find()).isTrue();
            assertThat(version.group(1)).isEqualTo(props.getProperty("version"));
            assertThat(jar.getManifest().getMainAttributes().getValue("Implementation-Version"))
                    .isEqualTo(props.getProperty("version"));
        }
    }

    @Test
    void theEmbeddedSparkIsThePinnedUpstreamJar() throws Exception {
        try (JarFile jar = new JarFile(TestEnvironment.erisJar().toFile())) {
            byte[] spark;
            try (var in = jar.getInputStream(jar.getEntry("eris-spark.jar"))) {
                spark = in.readAllBytes();
            }
            String hex =
                    java.util.HexFormat.of()
                            .formatHex(
                                    java.security.MessageDigest.getInstance("SHA-256")
                                            .digest(spark));
            String release;
            try (var in = jar.getInputStream(jar.getEntry("eris-release.json"))) {
                release = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            assertThat(release).contains("\"sha256\": \"" + hex + "\"");
            assertThat(hex)
                    .isEqualTo("647e8a81afbe414dba1df4ba15fd06c5d32d4cb544e68828405e8e074c2e16db");
            assertThat(spark).hasSize(3642581);
            assertThat(jar.getEntry("THIRD-PARTY-NOTICES")).isNotNull();
            assertThat(
                            new String(
                                    jar.getInputStream(jar.getEntry("THIRD-PARTY-NOTICES"))
                                            .readAllBytes(),
                                    StandardCharsets.UTF_8))
                    .contains("509aa7ac42023a536bc173bbe3ce75ef600c71c1")
                    .contains(hex);
        }
    }

    /** What Paper 1.21.1 build 133 lists in {@code META-INF/libraries.list} for the drivers. */
    private static final java.util.Map<String, String> PAPER_LIBRARIES_LIST =
            java.util.Map.of(
                    "mysql-connector-j-8.4.0.jar",
                    "d77962877d010777cff997015da90ee689f0f4bb76848340e1488f2b83332af5",
                    "protobuf-java-3.25.1.jar",
                    "48a8e58a1a8f82eff141a7a388d38dfe77d7a48d5e57c9066ee37f19147e20df",
                    "sqlite-jdbc-3.46.0.0.jar",
                    "e697df15be3f95219d80773c5f1002030e33e932adda186c1c86fd51df6691a9",
                    "maven-resolver-connector-basic-1.9.18.jar",
                    "f88d97d0f18571a675e73b45d6a9384b00322c9fae514ad6761d65b729a4e82a",
                    "maven-resolver-transport-http-1.9.18.jar",
                    "1fa02272da7a604718f22e2bc9775f14350487548ffc30a2ffaae1c2d1d1a58a",
                    "httpclient-4.5.14.jar",
                    "c8bc7e1c51a6d4ce72f40d2ebbabf1c4b68bfe76e732104b04381b493478e9d6",
                    "httpcore-4.4.16.jar",
                    "6c9b3dd142a09dc468e23ad39aad6f75a0f2b85125104469f026e52a474e464f",
                    "commons-codec-1.16.0.jar",
                    "56595fb20b0b85bc91d0d503dad50bb7f1b9afc0eed5dffa6cbb25929000484d",
                    "commons-lang-2.6.jar",
                    "50f11b09f877c294d56f24463f47d28f929cf5044f648661c0f0cfbae9a2f49c",
                    "jcl-over-slf4j-1.7.36.jar",
                    "ab57ca8fd223772c17365d121f59e94ecbf0ae59d08c03a3cb5b81071c019195");

    /**
     * ADR-026 decision 6: the drivers and the resolver chain are in the plugin layer, byte for byte
     * the jars Paper ships, and the MySQL jar is unmodified with its licence texts inside.
     */
    @Test
    void thePluginLayerCarriesPapersDriversAndResolverChainUnmodified() throws Exception {
        java.util.Map<String, byte[]> layer = new java.util.LinkedHashMap<>();
        try (JarFile jar = new JarFile(TestEnvironment.erisJar().toFile());
                JarInputStream platform =
                        new JarInputStream(jar.getInputStream(jar.getEntry("eris-platform.jar")))) {
            var entry = platform.getNextJarEntry();
            while (entry != null) {
                if (entry.getName().startsWith("eris/plugin-layer/") && !entry.isDirectory()) {
                    layer.put(
                            entry.getName().substring("eris/plugin-layer/".length()),
                            platform.readAllBytes());
                }
                entry = platform.getNextJarEntry();
            }
        }
        String index = new String(layer.get("layer.sha256"), StandardCharsets.UTF_8);
        for (var expected : PAPER_LIBRARIES_LIST.entrySet()) {
            assertThat(index).contains(expected.getValue() + "  " + expected.getKey());
            byte[] bytes = layer.get(expected.getKey());
            assertThat(bytes).as(expected.getKey()).isNotNull();
            assertThat(
                            java.util.HexFormat.of()
                                    .formatHex(
                                            java.security.MessageDigest.getInstance("SHA-256")
                                                    .digest(bytes)))
                    .as("SHA-256 of " + expected.getKey())
                    .isEqualTo(expected.getValue());
        }
        // The binding jar is first: its MavenLibraryResolver must win over paper-api's.
        assertThat(index.lines().findFirst().orElseThrow()).contains("eris-paper-binding-");
        // The layer's slf4j has a no-op provider, so the first plugin that touches slf4j (the Maven
        // Resolver) does not make it print the "no provider" notice (ADR-026).
        assertThat(index)
                .contains(
                        "5612367b12bac3eacf4e6ff4e06ce5ba1c83c4d8d6d5e2ea5f924635717a6d83  slf4j-nop-2.0.9.jar");
        assertThat(layer).containsKey("slf4j-nop-2.0.9.jar");
        // Postgres is not shipped, as on Paper.
        assertThat(layer.keySet()).noneMatch(name -> name.contains("postgresql"));
        // The MySQL jar still carries the licence texts and its driver service entry.
        java.util.Set<String> inside = new java.util.HashSet<>();
        try (JarInputStream mysql =
                new JarInputStream(
                        new ByteArrayInputStream(layer.get("mysql-connector-j-8.4.0.jar")))) {
            var entry = mysql.getNextJarEntry();
            while (entry != null) {
                inside.add(entry.getName());
                entry = mysql.getNextJarEntry();
            }
        }
        assertThat(inside)
                .contains("LICENSE", "README", "META-INF/services/java.sql.Driver")
                .contains("com/mysql/cj/jdbc/Driver.class");
    }
}
