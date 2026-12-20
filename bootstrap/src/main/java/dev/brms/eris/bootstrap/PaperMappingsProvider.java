// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.Checksum;
import dev.brms.eris.bootstrap.core.ErisException;
import dev.brms.eris.bootstrap.core.ErisSettings;
import dev.brms.eris.bootstrap.core.PinnedComponent;
import dev.brms.eris.bootstrap.core.PinnedEntry;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Fetches {@code reobf.tiny} for the Spigot plugin remapper on first need (ADR-017). It has the
 * shape of the bridge-api {@code MappingsProvider} port ({@code Optional<Path> reobfTiny()}); it
 * does not implement that interface because the bootstrap lives in the application class loader and
 * the interface in the game layer, so the platform adapts this class instead (see the L1-a report).
 *
 * <p>Nothing is read, written or downloaded until {@link #reobfTiny()} is called. The result,
 * including a failure, is remembered: the call is blocking and does its work once.
 *
 * <p>Sources, in order: the file already extracted into {@code .eris/mappings/} (verified again),
 * the local Paper jar named by {@code [plugins] remap-spigot-paper-jar}, then the pinned download.
 * Either way only the entry survives on disk and only after its own hash matched the pin; the Paper
 * jar of a download is deleted.
 */
public final class PaperMappingsProvider {

    /** The extracted file, inside {@code .eris/mappings/}. */
    static final String FILE_NAME = "reobf.tiny";

    /** The entry is a few MB; anything this large is not the file we pinned. */
    private static final long MAX_ENTRY_BYTES = 256L * 1024 * 1024;

    private final ServerDirectory server;
    private final ArtifactDownloader downloader;
    private final PinnedEntry pin;
    private final ErisSettings settings;
    private final PrintStream out;
    private boolean resolved;
    private Optional<Path> result = Optional.empty();

    PaperMappingsProvider(
            ServerDirectory server,
            ArtifactDownloader downloader,
            PinnedEntry pin,
            ErisSettings settings,
            PrintStream out) {
        this.server = server;
        this.downloader = downloader;
        this.pin = pin;
        this.settings = settings;
        this.out = out;
    }

    /**
     * The verified mapping file, or empty when it is unavailable (the stage is switched off, or the
     * download or the verification failed; one line says why). Blocking; safe from any thread.
     */
    public synchronized Optional<Path> reobfTiny() {
        if (!resolved) {
            resolved = true;
            result = settings.remapSpigot() ? obtain() : Optional.empty();
        }
        return result;
    }

    private Optional<Path> obtain() {
        Path target = mappingsDir().resolve(FILE_NAME);
        if (Files.isRegularFile(target) && hashOf(target).equals(pin.entryChecksum())) {
            return Optional.of(target);
        }
        try {
            Files.createDirectories(mappingsDir());
            Optional<Path> local = settings.remapSpigotPaperJar().flatMap(this::fromLocalJar);
            if (local.isPresent()) {
                return local;
            }
            return Optional.of(fromDownload());
        } catch (ErisException e) {
            out.println(
                    "[Eris] ERROR: the Spigot plugin mappings are unavailable: " + e.getMessage());
            return Optional.empty();
        } catch (IOException | UncheckedIOException e) {
            out.println("[Eris] ERROR: the Spigot plugin mappings are unavailable: " + e);
            return Optional.empty();
        }
    }

    private Optional<Path> fromLocalJar(String configured) {
        Path jar = server.root().resolve(configured).normalize();
        try {
            if (!Files.isRegularFile(jar)) {
                throw new IOException("no such file");
            }
            Path extracted = extract(jar);
            out.println(warning("the local Paper jar " + jar));
            return Optional.of(extracted);
        } catch (ErisException.ChecksumMismatch e) {
            out.println(
                    "[Eris] "
                            + jar
                            + " does not carry the pinned mappings ("
                            + e.getMessage()
                            + "); using the automatic download instead.");
        } catch (IOException | RuntimeException e) {
            out.println(
                    "[Eris] Cannot use "
                            + jar
                            + " as the Paper jar ("
                            + e.getMessage()
                            + "); using the automatic download instead.");
        }
        return Optional.empty();
    }

    private Path fromDownload() throws IOException {
        PinnedComponent archive = pin.archive();
        if (!"https".equalsIgnoreCase(archive.source().getScheme())) {
            throw new ErisException.NetworkFailure(
                    "Refusing to download " + archive.id() + " over " + archive.source(), null);
        }
        out.println(
                warning(
                        "PaperMC ("
                                + archive.source()
                                + ", sha256 "
                                + archive.checksum().hex()
                                + ")"));
        Path jar = server.resolve(archive.relativePath());
        Files.createDirectories(jar.getParent());
        Path temp = jar.resolveSibling(jar.getFileName() + ".eris-tmp");
        try {
            downloader.download(archive.source(), temp, archive.size());
            Preparer.verify(archive, temp);
            Files.move(
                    temp, jar, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return extract(jar);
        } finally {
            Files.deleteIfExists(temp);
            Files.deleteIfExists(jar);
        }
    }

    /** Reads the entry into a temporary file, checks its hash, then moves it into place. */
    private Path extract(Path jar) throws IOException {
        Path target = mappingsDir().resolve(FILE_NAME);
        Path temp = target.resolveSibling(FILE_NAME + ".eris-tmp");
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry(pin.entry());
            if (entry == null || entry.isDirectory()) {
                throw new ErisException.ChecksumMismatch("it has no entry " + pin.entry());
            }
            try (InputStream in = zip.getInputStream(entry);
                    OutputStream file = Files.newOutputStream(temp)) {
                copyAtMost(in, file);
            }
            Checksum actual = hashOf(temp);
            if (!actual.equals(pin.entryChecksum())) {
                throw new ErisException.ChecksumMismatch(
                        pin.entry() + " has hash " + actual + ", expected " + pin.entryChecksum());
            }
            Files.move(
                    temp,
                    target,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
            return target;
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void copyAtMost(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        long total = 0;
        int read;
        while ((read = in.read(buffer)) > 0) {
            total += read;
            if (total > MAX_ENTRY_BYTES) {
                throw new ErisException.ChecksumMismatch("the entry is larger than expected");
            }
            out.write(buffer, 0, read);
        }
    }

    private Checksum hashOf(Path file) {
        return FileHasher.hash(file, pin.entryChecksum().algorithm());
    }

    private Path mappingsDir() {
        return server.erisDir().resolve("mappings");
    }

    private String warning(String source) {
        return "[Eris] WARN: Spigot-mapped plugins need the Paper mappings, which Eris reads from "
                + source
                + ". reobf.tiny contains Mojang mappings that Mojang's licence does not allow to"
                + " redistribute \"complete and unmodified\". The file stays on this machine in"
                + " .eris/mappings/: do not copy it into a distribution or an image. To turn the"
                + " remapper off, set [plugins] remap-spigot = false in eris.toml.";
    }
}
