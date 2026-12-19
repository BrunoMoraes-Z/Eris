// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.Checksum;
import dev.brms.eris.bootstrap.core.ErisException;
import dev.brms.eris.bootstrap.core.LaunchRequest.PlatformEntry;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Makes sure the embedded platform jar is in {@code .eris/runtime/maven/} (a Maven layout FML reads
 * through {@code --fml.mavenRoots}), writing it only when missing or different.
 */
final class PlatformExtractor {

    private final ServerDirectory server;

    PlatformExtractor(ServerDirectory server) {
        this.server = server;
    }

    Path mavenRoot() {
        return server.erisDir().resolve("runtime").resolve("maven");
    }

    PlatformEntry ensureExtracted(EmbeddedPlatform platform) {
        Path target = mavenRoot().resolve(platform.relativePath());
        if (!matches(target, platform.sha256())) {
            write(platform, target);
        }
        return new PlatformEntry(mavenRoot(), platform.coordinate());
    }

    private static boolean matches(Path file, Checksum expected) {
        return Files.isRegularFile(file)
                && FileHasher.hash(file, expected.algorithm()).equals(expected);
    }

    private static void write(EmbeddedPlatform platform, Path target) {
        Path temp = target.resolveSibling(target.getFileName() + ".eris-tmp");
        try {
            Files.createDirectories(target.getParent());
            try (InputStream in = platform.content().open()) {
                Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
            }
            Checksum actual = FileHasher.hash(temp, platform.sha256().algorithm());
            if (!actual.equals(platform.sha256())) {
                throw new ErisException.ChecksumMismatch(
                        "The embedded Eris platform does not match its recorded hash: expected "
                                + platform.sha256()
                                + ", got "
                                + actual
                                + ". This jar is corrupted; download it again.");
            }
            // Fails on Windows when another running server holds the jar open.
            Files.move(
                    temp,
                    target,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new ErisException.InvalidServerDirectory(
                    "Cannot write the Eris platform to "
                            + target
                            + ": "
                            + e
                            + ". Stop any other server running from this directory and retry.");
        } finally {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException ignored) {
                // Harmless leftover; the next boot overwrites it.
            }
        }
    }
}
