// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bootstrap.core.PinnedComponent;
import dev.brms.eris.bootstrap.core.PinnedEntry;
import dev.brms.eris.bootstrap.core.ReleaseManifest;
import dev.brms.eris.bootstrap.core.ReleaseManifestJson;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** The checked-in release data for 1.21.1 parses and pins what the architecture says it pins. */
class ReleaseFileTest {

    @Test
    void checkedInReleaseDataIsValid() throws IOException {
        Path file = Path.of(System.getProperty("eris.release.file"));

        ReleaseManifest release =
                ReleaseManifestJson.parse(Files.readString(file, StandardCharsets.UTF_8));

        assertThat(release.minecraft()).isEqualTo("1.21.1");
        assertThat(release.neoForge()).isEqualTo("21.1.268");
        assertThat(release.javaMajor()).isEqualTo(21);
        assertThat(release.installer().checksum().hex())
                .isEqualTo("616fbe33217edd12e7a74b0264176efa831a1cdd");
        assertThat(release.serverJar().source().getHost()).isEqualTo("piston-data.mojang.com");
        assertThat(release.installer().source().getHost()).isEqualTo("maven.neoforged.net");
        assertThat(release.serverJar().source().toString())
                .contains(release.serverJar().checksum().hex());
    }

    @Test
    void checkedInReleaseDataPinsThePaperMappingsOutsidePrepare() throws IOException {
        Path file = Path.of(System.getProperty("eris.release.file"));
        ReleaseManifest release =
                ReleaseManifestJson.parse(Files.readString(file, StandardCharsets.UTF_8));

        PinnedEntry pin = release.paperMappings().orElseThrow();

        assertThat(pin.archive().id()).isEqualTo("paper-mappings-source");
        assertThat(pin.archive().source().toString())
                .isEqualTo(
                        "https://repo.papermc.io/repository/maven-public/io/papermc/paper/"
                                + "dev-bundle/1.21.1-R0.1-SNAPSHOT/"
                                + "dev-bundle-1.21.1-R0.1-20250328.161643-128.zip");
        assertThat(pin.archive().size()).isEqualTo(24_950_402L);
        assertThat(pin.archive().checksum().toString())
                .isEqualTo(
                        "SHA-256:d14c2c1773b15351f39fc78d8c0b4fa2131f04fc82bea90ea57f82fefac0a32e");
        assertThat(pin.archive().relativePath())
                .isEqualTo(".eris/mappings/paper-dev-bundle-1.21.1-128.zip");
        assertThat(pin.entry()).isEqualTo("data/mojang+yarn-spigot-reobf.tiny");
        assertThat(pin.entryChecksum().hex())
                .isEqualTo("2c6ab97f550526f9e7c363ec5352500afa558525beda078a5a3f9673cbec9cfd");
        PinnedComponent launcher = pin.launcher().orElseThrow();
        assertThat(launcher.source().toString())
                .isEqualTo(
                        "https://fill-data.papermc.io/v1/objects/"
                                + "39bd8c00b9e18de91dcabd3cc3dcfa5328685a53b7187a2f63280c22e2d287b9/"
                                + "paper-1.21.1-133.jar");
        assertThat(launcher.size()).isEqualTo(49_394_394L);
        assertThat(launcher.checksum().hex())
                .isEqualTo("39bd8c00b9e18de91dcabd3cc3dcfa5328685a53b7187a2f63280c22e2d287b9");
        assertThat(launcher.relativePath()).isEqualTo(".eris/mappings/paper-1.21.1-133.jar");
        assertThat(release.components()).doesNotContain(launcher);
        assertThat(release.components()).doesNotContain(pin.archive());
        assertThat(release.fingerprint()).doesNotContain("paper");
    }

    @Test
    void optionsParsingKeepsServerArgumentsInOrder() {
        Options options =
                Options.parse(java.util.List.of("nogui", "--eris-no-banner", "--world", "w"));

        assertThat(options.noBanner()).isTrue();
        assertThat(options.serverArguments()).containsExactly("nogui", "--world", "w");
    }
}
