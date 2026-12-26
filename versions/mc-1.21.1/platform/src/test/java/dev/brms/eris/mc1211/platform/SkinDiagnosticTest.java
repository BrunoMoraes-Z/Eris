// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

class SkinDiagnosticTest {

    @Test
    void theDescriptionNeverHoldsTheValueOrTheSignature() {
        GameProfile profile = new GameProfile(UUID.randomUUID(), "Probe");
        assertThat(SkinDiagnostic.describe(profile)).isEqualTo("no textures");

        profile.getProperties()
                .put("textures", new Property("textures", "secretvalue", "secretsignature"));

        assertThat(SkinDiagnostic.describe(profile))
                .matches(
                        "textures value [0-9a-f]{8} \\(11 chars\\), "
                                + "signature present [0-9a-f]{8} \\(15 chars\\)")
                .doesNotContain("secret");
    }

    @Test
    void theDiagnosticIsOffUnlessTheFileAsksForIt(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("eris.toml");
        var logger = LoggerFactory.getLogger("test");
        assertThat(SkinDiagnostic.enabled(file, logger)).isFalse();

        Files.writeString(file, "[diagnostics]\nskin = true\n");

        assertThat(SkinDiagnostic.enabled(file, logger)).isTrue();
    }
}
