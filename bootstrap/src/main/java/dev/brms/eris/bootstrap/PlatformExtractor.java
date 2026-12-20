// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.BundledMod;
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
        return ensureExtracted(
                "Eris platform",
                platform.relativePath(),
                platform.coordinate(),
                platform.sha256(),
                platform.content());
    }

    /** The same for the bundled spark jar; its hash is the one pinned in the release data. */
    PlatformEntry ensureExtracted(BundledMod mod, EmbeddedPlatform.Content content) {
        return ensureExtracted(
                "bundled " + mod.modId(),
                mod.relativePath(),
                mod.coordinate(),
                mod.sha256(),
                content);
    }

    private PlatformEntry ensureExtracted(
            String what,
            String relativePath,
            String coordinate,
            Checksum sha256,
            EmbeddedPlatform.Content content) {
        Path target = mavenRoot().resolve(relativePath);
        if (!matches(target, sha256)) {
            write(what, content, sha256, target);
        }
        return new PlatformEntry(mavenRoot(), coordinate);
    }

    private static boolean matches(Path file, Checksum expected) {
        return Files.isRegularFile(file)
                && FileHasher.hash(file, expected.algorithm()).equals(expected);
    }

    private static void write(
            String what, EmbeddedPlatform.Content content, Checksum expected, Path target) {
        Path temp = target.resolveSibling(target.getFileName() + ".eris-tmp");
        try {
            Files.createDirectories(target.getParent());
            try (InputStream in = content.open()) {
                Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
            }
            Checksum actual = FileHasher.hash(temp, expected.algorithm());
            if (!actual.equals(expected)) {
                throw new ErisException.ChecksumMismatch(
                        "The embedded "
                                + what
                                + " does not match its recorded hash: expected "
                                + expected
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
                    "Cannot write the "
                            + what
                            + " to "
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
