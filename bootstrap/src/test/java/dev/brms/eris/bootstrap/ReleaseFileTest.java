// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;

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
    void optionsParsingKeepsServerArgumentsInOrder() {
        Options options =
                Options.parse(java.util.List.of("nogui", "--eris-no-banner", "--world", "w"));

        assertThat(options.noBanner()).isTrue();
        assertThat(options.serverArguments()).containsExactly("nogui", "--world", "w");
    }
}
