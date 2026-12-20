// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.loader.LibraryConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

class LibrarySettingsTest {

    private static final Logger LOGGER = LoggerFactory.getLogger("eris-test");

    @TempDir Path dir;

    private LibraryConfig load(String content) throws IOException {
        Path file = dir.resolve(LibrarySettings.FILE);
        Files.writeString(file, content);
        return LibrarySettings.load(file, dir.resolve("libs"), LOGGER);
    }

    @Test
    void anAbsentFileGivesPapersDefaultsWithThreeMinutesAndIsNotCreated() {
        Path file = dir.resolve(LibrarySettings.FILE);

        LibraryConfig config = LibrarySettings.load(file, dir.resolve("libs"), LOGGER);

        assertThat(config.mirror()).isEmpty();
        assertThat(config.connectTimeoutSeconds()).isEqualTo(10);
        assertThat(config.requestTimeoutSeconds()).isEqualTo(180);
        assertThat(config.offline()).isFalse();
        assertThat(config.allowInsecure()).isTrue();
        assertThat(config.directory()).isEqualTo(dir.resolve("libs"));
        assertThat(file).doesNotExist();
        assertThat(dir.resolve("libs")).doesNotExist();
    }

    @Test
    void everyKeyIsRead() throws IOException {
        LibraryConfig config =
                load(
                        """
                        mirror = "http://127.0.0.1:8080/maven/"
                        connect-timeout-seconds = 3
                        request-timeout-seconds = 20 # trailing
                        offline = true
                        allow-insecure = false
                        """);

        assertThat(config.mirror()).isEqualTo("http://127.0.0.1:8080/maven");
        assertThat(config.connectTimeoutSeconds()).isEqualTo(3);
        assertThat(config.requestTimeoutSeconds()).isEqualTo(20);
        assertThat(config.offline()).isTrue();
        assertThat(config.allowInsecure()).isFalse();
    }

    @Test
    void aBadValueFallsBackToItsDefaultAndTheOthersStay() throws IOException {
        LibraryConfig config =
                load(
                        """
                        mirror = "ftp://example.com/maven"
                        connect-timeout-seconds = 0
                        request-timeout-seconds = "soon"
                        offline = "yes"
                        allow-insecure = false
                        """);

        assertThat(config.mirror()).isEmpty();
        assertThat(config.connectTimeoutSeconds()).isEqualTo(10);
        assertThat(config.requestTimeoutSeconds()).isEqualTo(180);
        assertThat(config.offline()).isFalse();
        assertThat(config.allowInsecure()).isFalse();
    }

    @Test
    void anUnreadableFileGivesTheDefaults() throws IOException {
        assertThat(load("this is = = not toml ["))
                .isEqualTo(LibraryConfig.defaults(dir.resolve("libs")));
    }
}
