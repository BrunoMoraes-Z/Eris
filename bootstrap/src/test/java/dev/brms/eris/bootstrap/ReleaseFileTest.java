// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;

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
                        "https://fill-data.papermc.io/v1/objects/"
                                + "39bd8c00b9e18de91dcabd3cc3dcfa5328685a53b7187a2f63280c22e2d287b9/"
                                + "paper-1.21.1-133.jar");
        assertThat(pin.archive().size()).isEqualTo(49_394_394L);
        assertThat(pin.archive().checksum().toString())
                .isEqualTo(
                        "SHA-256:39bd8c00b9e18de91dcabd3cc3dcfa5328685a53b7187a2f63280c22e2d287b9");
        assertThat(pin.archive().relativePath()).isEqualTo(".eris/mappings/paper-1.21.1-133.jar");
        assertThat(pin.entry()).isEqualTo("META-INF/mappings/reobf.tiny");
        assertThat(pin.entryChecksum().hex())
                .isEqualTo("2c6ab97f550526f9e7c363ec5352500afa558525beda078a5a3f9673cbec9cfd");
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
