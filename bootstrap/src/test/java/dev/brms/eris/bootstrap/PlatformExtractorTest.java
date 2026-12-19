// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bootstrap.core.Checksum;
import dev.brms.eris.bootstrap.core.ErisException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlatformExtractorTest {

    @TempDir Path tmp;

    private static EmbeddedPlatform platform(byte[] jar) throws Exception {
        String hex = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(jar));
        return new EmbeddedPlatform(
                "1.0.0", Checksum.sha256(hex), () -> new java.io.ByteArrayInputStream(jar));
    }

    @Test
    void extractsTheJarAndLeavesNoTempFile() throws Exception {
        byte[] jar = "jar".getBytes(StandardCharsets.UTF_8);
        PlatformExtractor extractor = new PlatformExtractor(new ServerDirectory(tmp));
        EmbeddedPlatform platform = platform(jar);

        extractor.ensureExtracted(platform);

        Path target = extractor.mavenRoot().resolve(platform.relativePath());
        assertThat(target).hasBinaryContent(jar);
        assertThat(target.resolveSibling(target.getFileName() + ".eris-tmp")).doesNotExist();
    }

    @Test
    void anUnreplaceableTargetFailsWithAClearErisException() throws Exception {
        EmbeddedPlatform platform = platform("jar".getBytes(StandardCharsets.UTF_8));
        PlatformExtractor extractor = new PlatformExtractor(new ServerDirectory(tmp));
        // A non-empty directory in place of the jar makes the replacing move fail the way a jar
        // locked by another process does.
        Path target = extractor.mavenRoot().resolve(platform.relativePath());
        Files.createDirectories(target);
        Files.writeString(target.resolve("blocker"), "x");

        assertThatThrownBy(() -> extractor.ensureExtracted(platform))
                .isInstanceOf(ErisException.class)
                .hasMessageContaining("Cannot write the Eris platform")
                .hasMessageContaining("Stop any other server");
    }
}
