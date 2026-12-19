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

/** The shipped jar agrees with itself about the platform version. */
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
}
