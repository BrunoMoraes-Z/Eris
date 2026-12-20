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
}
