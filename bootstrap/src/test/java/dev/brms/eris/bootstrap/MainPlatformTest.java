// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Reading the platform resources the distribution build packs next to the bootstrap. */
class MainPlatformTest {

    @TempDir Path tmp;

    @Test
    void absentResourcesMeanNoPlatform() throws Exception {
        try (URLClassLoader loader = new URLClassLoader(new URL[] {tmp.toUri().toURL()}, null)) {
            assertThat(Main.loadPlatform(loader)).isEmpty();
        }
    }

    @Test
    void propertiesAndJarAreReadAndTheContentStreams() throws Exception {
        byte[] jar = "jar bytes".getBytes(StandardCharsets.UTF_8);
        Files.write(tmp.resolve("eris-platform.jar"), jar);
        String hex = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(jar));
        Files.writeString(
                tmp.resolve("eris-platform.properties"), "version=2.0.0\nsha256=" + hex + "\n");

        try (URLClassLoader loader = new URLClassLoader(new URL[] {tmp.toUri().toURL()}, null)) {
            Optional<EmbeddedPlatform> platform = Main.loadPlatform(loader);

            assertThat(platform).isPresent();
            assertThat(platform.get().coordinate()).isEqualTo("dev.brms.eris:eris-platform:2.0.0");
            assertThat(platform.get().sha256().hex()).isEqualTo(hex);
            try (var in = platform.get().content().open()) {
                assertThat(in.readAllBytes()).isEqualTo(jar);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        }
    }
}
