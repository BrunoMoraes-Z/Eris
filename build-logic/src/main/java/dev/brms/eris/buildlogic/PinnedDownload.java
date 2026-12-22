// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.buildlogic;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;

/**
 * Downloads a file pinned by SHA-256, with a bounded number of attempts. The hash of the target is
 * recomputed on every call, and nothing that does not match it is ever left at the target.
 */
public final class PinnedDownload {

    private PinnedDownload() {}

    /**
     * @param attempts how many downloads are tried at most, at least 1
     * @param pause the wait before the second attempt; it grows linearly with each further one
     * @throws IOException when every attempt failed; the message names the last failure
     */
    public static void fetch(
            URI source,
            Path target,
            String sha256,
            String userAgent,
            int attempts,
            Duration pause)
            throws IOException, InterruptedException {
        if (Files.isRegularFile(target) && sha256(target).equals(sha256)) {
            return;
        }
        Files.createDirectories(target.toAbsolutePath().getParent());
        Path part = target.resolveSibling(target.getFileName() + ".part");
        IOException last = null;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            if (attempt > 1) {
                Thread.sleep(pause.multipliedBy(attempt - 1L).toMillis());
            }
            try {
                download(source, part, userAgent);
                String actual = sha256(part);
                if (!actual.equals(sha256)) {
                    throw new IOException(
                            "SHA-256 mismatch: expected " + sha256 + ", got " + actual);
                }
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (IOException e) {
                last = e;
                System.out.println(
                        "Download " + attempt + " of " + attempts + " of " + source + " failed: " + e);
            } finally {
                Files.deleteIfExists(part);
            }
        }
        throw new IOException(
                "Could not download " + source + " in " + attempts + " attempts: " + last, last);
    }

    private static void download(URI source, Path to, String userAgent) throws IOException {
        URLConnection connection = source.toURL().openConnection();
        connection.setRequestProperty("User-Agent", userAgent);
        connection.setConnectTimeout(30_000);
        connection.setReadTimeout(120_000);
        try (InputStream in = connection.getInputStream()) {
            Files.copy(in, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static String sha256(Path file) throws IOException {
        try (DigestInputStream in =
                new DigestInputStream(
                        Files.newInputStream(file), MessageDigest.getInstance("SHA-256"))) {
            in.transferTo(java.io.OutputStream.nullOutputStream());
            return HexFormat.of().formatHex(in.getMessageDigest().digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
