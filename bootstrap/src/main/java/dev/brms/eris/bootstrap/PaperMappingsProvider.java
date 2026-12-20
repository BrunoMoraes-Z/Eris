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
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Optional;
import java.util.UUID;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Fetches {@code reobf.tiny} for the Spigot plugin remapper on first need (ADR-017, Amendment E).
 * It has the shape of the bridge-api {@code MappingsProvider} port ({@code Optional<Path>
 * reobfTiny()}); it does not implement that interface because the bootstrap lives in the
 * application class loader and the interface in the game layer, so the platform adapts this class
 * instead (see the L1-a report).
 *
 * <p>Nothing is read, written or downloaded until {@link #reobfTiny()} is called. The result,
 * including a failure, is remembered: the call is blocking and does its work once.
 *
 * <p>Sources, in order: the file already extracted into {@code .eris/mappings/} (verified again),
 * the local Paper jar named by {@code [plugins] remap-spigot-paper-jar} (a patched server jar, a
 * dev-bundle or a Paperclip launcher, told apart by their entries), then the pinned dev-bundle
 * download and, when that fails, the pinned Paperclip launcher run once in patch-only mode. Either
 * way only the entry survives on disk and only after its own hash matched the pin; every download
 * and work directory is deleted.
 */
public final class PaperMappingsProvider {

    /** The extracted file, inside {@code .eris/mappings/}. */
    static final String FILE_NAME = "reobf.tiny";

    /** Where a patched Paper server jar (and so a launcher's output) keeps the mappings. */
    static final String PATCHED_JAR_ENTRY = "META-INF/mappings/reobf.tiny";

    /** Where Paper's dev-bundle keeps the same file. */
    static final String DEV_BUNDLE_ENTRY = "data/mojang+yarn-spigot-reobf.tiny";

    private static final String PATCHES_LIST = "META-INF/patches.list";
    private static final String DOWNLOAD_CONTEXT = "META-INF/download-context";
    private static final String LAUNCHER_MAIN = "io.papermc.paperclip.Main";
    private static final String WORK_PREFIX = "work-";
    private static final String BUNDLE_PREFIX = "paper-dev-bundle-";
    private static final String TEMP_SUFFIX = ".eris-tmp";

    /** The entry is a few MB; anything this large is not the file we pinned. */
    private static final long MAX_ENTRY_BYTES = 256L * 1024 * 1024;

    /** What a local Paper file turned out to be. */
    enum Layout {
        PATCHED_JAR,
        DEV_BUNDLE,
        LAUNCHER,
        NONE
    }

    private final ServerDirectory server;
    private final ArtifactDownloader downloader;
    private final PinnedEntry pin;
    private final PinnedComponent serverJar;
    private final ErisSettings settings;
    private final PrintStream out;
    private final PatchOnlyRunner runner;
    private boolean resolved;
    private Optional<Path> result = Optional.empty();

    PaperMappingsProvider(
            ServerDirectory server,
            ArtifactDownloader downloader,
            PinnedEntry pin,
            PinnedComponent serverJar,
            ErisSettings settings,
            PrintStream out) {
        this(server, downloader, pin, serverJar, settings, out, new ProcessPatchOnlyRunner());
    }

    PaperMappingsProvider(
            ServerDirectory server,
            ArtifactDownloader downloader,
            PinnedEntry pin,
            PinnedComponent serverJar,
            ErisSettings settings,
            PrintStream out,
            PatchOnlyRunner runner) {
        this.server = server;
        this.downloader = downloader;
        this.pin = pin;
        this.serverJar = serverJar;
        this.settings = settings;
        this.out = out;
        this.runner = runner;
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
        try {
            removeLeftovers();
            if (Files.isRegularFile(target) && hashOf(target).equals(pin.entryChecksum())) {
                return Optional.of(target);
            }
            Files.createDirectories(mappingsDir());
            Optional<Path> local = settings.remapSpigotPaperJar().flatMap(this::fromLocalJar);
            if (local.isPresent()) {
                return local;
            }
            return fromDownload();
        } catch (ErisException e) {
            out.println(
                    "[Eris] ERROR: the Spigot plugin mappings are unavailable: " + e.getMessage());
            return Optional.empty();
        } catch (IOException | RuntimeException e) {
            out.println("[Eris] ERROR: the Spigot plugin mappings are unavailable: " + reason(e));
            return Optional.empty();
        }
    }

    // ---- local jar -------------------------------------------------------------------------

    /** Tells the Paper layouts apart by their entries; the file must be a readable zip. */
    static Layout classify(Path file) throws IOException {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            if (zip.getEntry(PATCHED_JAR_ENTRY) != null) {
                return Layout.PATCHED_JAR;
            }
            if (zip.getEntry(DEV_BUNDLE_ENTRY) != null) {
                return Layout.DEV_BUNDLE;
            }
            ZipEntry manifest = zip.getEntry("META-INF/MANIFEST.MF");
            if (zip.getEntry(PATCHES_LIST) != null && manifest != null) {
                try (InputStream in = zip.getInputStream(manifest)) {
                    String main = new Manifest(in).getMainAttributes().getValue("Main-Class");
                    if (main != null && LAUNCHER_MAIN.equals(main.trim())) {
                        return Layout.LAUNCHER;
                    }
                }
            }
            return Layout.NONE;
        }
    }

    private Optional<Path> fromLocalJar(String configured) {
        Path jar = null;
        try {
            jar = server.root().resolve(configured).normalize();
            if (!Files.isRegularFile(jar)) {
                throw new IOException("no such file");
            }
            Layout layout = classify(jar);
            Path extracted;
            switch (layout) {
                case PATCHED_JAR -> extracted = extract(jar, PATCHED_JAR_ENTRY);
                case DEV_BUNDLE -> extracted = extract(jar, DEV_BUNDLE_ENTRY);
                case LAUNCHER -> extracted = viaLauncher(jar);
                default -> {
                    out.println(
                            "[Eris] "
                                    + jar
                                    + " has none of the known Paper layouts (patched server jar,"
                                    + " dev-bundle, Paperclip launcher); using the automatic"
                                    + " download instead.");
                    return Optional.empty();
                }
            }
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
                            + (jar != null ? jar : configured)
                            + " as the Paper jar ("
                            + reason(e)
                            + "); using the automatic download instead.");
        }
        return Optional.empty();
    }

    // ---- pinned download -------------------------------------------------------------------

    private Optional<Path> fromDownload() {
        PinnedComponent archive = pin.archive();
        String primaryReason;
        try {
            Path extracted = fromDevBundle();
            out.println(
                    warning(
                            "PaperMC ("
                                    + archive.source()
                                    + ", sha256 "
                                    + archive.checksum().hex()
                                    + ")"));
            return Optional.of(extracted);
        } catch (IOException | RuntimeException e) {
            primaryReason = reason(e);
        }
        if (pin.launcher().isEmpty()) {
            out.println(
                    "[Eris] ERROR: the Spigot plugin mappings are unavailable: " + primaryReason);
            return Optional.empty();
        }
        PinnedComponent launcher = pin.launcher().get();
        out.println(
                "[Eris] INFO: the Paper mappings could not be obtained from "
                        + archive.source()
                        + " ("
                        + primaryReason
                        + "); falling back to the Paper 1.21.1 build 133 launcher (about 49 MB,"
                        + " run once in a child process).");
        try {
            Path extracted = fromLauncherDownload(launcher);
            out.println(
                    warning(
                            "PaperMC (the Paperclip launcher "
                                    + launcher.source()
                                    + ", sha256 "
                                    + launcher.checksum().hex()
                                    + ", patched locally by running it once)"));
            return Optional.of(extracted);
        } catch (IOException | RuntimeException e) {
            out.println(
                    "[Eris] ERROR: the Spigot plugin mappings are unavailable: "
                            + primaryReason
                            + "; fallback: "
                            + reason(e)
                            + ". Set [plugins] remap-spigot-paper-jar to a local Paper jar, or"
                            + " [plugins] remap-spigot = false.");
            return Optional.empty();
        }
    }

    private static String reason(Exception e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.toString() : message;
    }

    private Path fromDevBundle() throws IOException {
        PinnedComponent archive = pin.archive();
        Path file = downloadVerified(archive);
        try {
            return extract(file, pin.entry());
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private Path fromLauncherDownload(PinnedComponent launcher) throws IOException {
        Path file = downloadVerified(launcher);
        try {
            return viaLauncher(file);
        } finally {
            Files.deleteIfExists(file);
        }
    }

    /**
     * Downloads over https into a temporary file, checks size and hash and moves it into place. The
     * caller deletes the result; a failed attempt cleans up after itself.
     */
    private Path downloadVerified(PinnedComponent component) throws IOException {
        if (!"https".equalsIgnoreCase(component.source().getScheme())) {
            throw new ErisException.NetworkFailure(
                    "Refusing to download " + component.id() + " over " + component.source(), null);
        }
        Path file = server.resolve(component.relativePath());
        Files.createDirectories(file.getParent());
        Path temp = file.resolveSibling(file.getFileName() + TEMP_SUFFIX);
        try {
            downloader.download(component.source(), temp, component.size());
            Preparer.verify(component, temp);
            Files.move(
                    temp,
                    file,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
            return file;
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(file);
            throw e;
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    // ---- launcher, patch-only --------------------------------------------------------------

    /**
     * Runs a Paperclip launcher once in patch-only mode inside a fresh work directory, takes the
     * mappings from the patched jar it builds, and deletes the work directory.
     */
    private Path viaLauncher(Path launcher) throws IOException {
        Path work =
                mappingsDir().resolve(WORK_PREFIX + UUID.randomUUID().toString().substring(0, 8));
        if (work.toString().contains("!")) {
            // Paperclip exits when its working directory path holds '!'.
            throw new IOException(
                    "the work directory "
                            + work
                            + " has a '!' in its path, which Paperclip refuses");
        }
        try {
            Files.createDirectories(work);
            seedMojangJar(launcher, work);
            runner.run(launcher, work, work.resolve("paperclip.log"));
            Path patched = producedJar(launcher, work);
            return extract(patched, PATCHED_JAR_ENTRY);
        } finally {
            deleteTree(work);
        }
    }

    private void seedMojangJar(Path launcher, Path work) throws IOException {
        Path source = server.resolve(serverJar.relativePath());
        String fileName = downloadContextFileName(launcher);
        if (fileName != null && Files.isRegularFile(source)) {
            Path cache = Files.createDirectories(work.resolve("cache"));
            Files.copy(source, cache.resolve(fileName));
            out.println(
                    "[Eris] INFO: running the Paper launcher once in "
                            + work
                            + " (the verified Mojang server jar is reused, no extra download).");
        } else {
            out.println(
                    "[Eris] INFO: running the Paper launcher once in "
                            + work
                            + " (the launcher will download the Mojang server jar itself and check"
                            + " its hash).");
        }
    }

    /** Third tab-separated column of {@code download-context}, or null when it is unusable. */
    private static String downloadContextFileName(Path launcher) throws IOException {
        String text = readText(launcher, DOWNLOAD_CONTEXT);
        if (text == null) {
            return null;
        }
        String[] columns = text.strip().split("\t");
        if (columns.length < 3) {
            return null;
        }
        String name = columns[2].strip();
        boolean safe =
                !name.isEmpty()
                        && !name.equals("..")
                        && !name.equals(".")
                        && name.indexOf('/') < 0
                        && name.indexOf('\\') < 0
                        && name.indexOf('\0') < 0;
        return safe ? name : null;
    }

    /** The patched jar's location: output path of the {@code versions} row of patches.list. */
    private static Path producedJar(Path launcher, Path work) throws IOException {
        String text = readText(launcher, PATCHES_LIST);
        if (text == null) {
            throw new IOException("the launcher has no " + PATCHES_LIST);
        }
        for (String line : text.split("\r?\n")) {
            String[] columns = line.split("\t");
            if (columns.length >= 7 && columns[0].equals("versions")) {
                Path versions = work.resolve("versions").normalize();
                Path jar = versions.resolve(columns[6]).normalize();
                if (!jar.startsWith(versions) || !Files.isRegularFile(jar)) {
                    throw new IOException(
                            "the launcher did not produce the patched jar " + columns[6]);
                }
                return jar;
            }
        }
        throw new IOException(PATCHES_LIST + " has no versions row");
    }

    private static String readText(Path jar, String entryName) throws IOException {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry(entryName);
            if (entry == null || entry.isDirectory() || entry.getSize() > 1024 * 1024) {
                return null;
            }
            try (InputStream in = zip.getInputStream(entry)) {
                return new String(in.readNBytes(1024 * 1024), StandardCharsets.UTF_8);
            }
        }
    }

    // ---- cleanup ---------------------------------------------------------------------------

    /**
     * Removes what a killed run left behind: direct children of {@code .eris/mappings/} only, by
     * the names this class creates.
     */
    private void removeLeftovers() throws IOException {
        Path dir = mappingsDir();
        if (!Files.isDirectory(dir)) {
            return;
        }
        Path keep = null;
        try {
            keep =
                    settings.remapSpigotPaperJar()
                            .map(c -> server.root().resolve(c).normalize())
                            .orElse(null);
        } catch (java.nio.file.InvalidPathException e) {
            // An unusable configured path cannot name a file to keep.
        }
        try (var children = Files.list(dir)) {
            for (Path child : (Iterable<Path>) children::iterator) {
                String name = child.getFileName().toString();
                if (child.equals(keep)) {
                    continue;
                }
                if (name.startsWith(WORK_PREFIX)
                        && Files.isDirectory(child, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    deleteTree(child);
                } else if (isOwnTemporary(name)
                        && Files.isRegularFile(child, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    Files.deleteIfExists(child);
                }
            }
        }
    }

    private boolean isOwnTemporary(String name) {
        if (name.equals(FILE_NAME + TEMP_SUFFIX)
                || (name.startsWith(BUNDLE_PREFIX)
                        && (name.endsWith(".zip") || name.endsWith(".zip" + TEMP_SUFFIX)))) {
            return true;
        }
        for (PinnedComponent component : pinnedSources()) {
            String file = Path.of(component.relativePath()).getFileName().toString();
            if (name.equals(file) || name.equals(file + TEMP_SUFFIX)) {
                return true;
            }
        }
        return false;
    }

    private java.util.List<PinnedComponent> pinnedSources() {
        java.util.List<PinnedComponent> all = new java.util.ArrayList<>();
        all.add(pin.archive());
        pin.launcher().ifPresent(all::add);
        return all;
    }

    /** Deletes a directory and everything in it; never follows links, never leaves {@code root}. */
    private static void deleteTree(Path root) {
        if (!Files.exists(root, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try {
            Files.walkFileTree(
                    root,
                    new SimpleFileVisitor<>() {
                        @Override
                        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs)
                                throws IOException {
                            Files.deleteIfExists(file);
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult postVisitDirectory(Path dir, IOException exc)
                                throws IOException {
                            Files.deleteIfExists(dir);
                            return FileVisitResult.CONTINUE;
                        }
                    });
        } catch (IOException e) {
            // Best effort; the next start removes what is left.
        }
    }

    // ---- extraction ------------------------------------------------------------------------

    /** Reads the entry into a temporary file, checks its hash, then moves it into place. */
    private Path extract(Path jar, String entryName) throws IOException {
        Path target = mappingsDir().resolve(FILE_NAME);
        Path temp = target.resolveSibling(FILE_NAME + TEMP_SUFFIX);
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry(entryName);
            if (entry == null || entry.isDirectory()) {
                throw new ErisException.ChecksumMismatch("it has no entry " + entryName);
            }
            try (InputStream in = zip.getInputStream(entry);
                    OutputStream file = Files.newOutputStream(temp)) {
                copyAtMost(in, file);
            }
            Checksum actual = hashOf(temp);
            if (!actual.equals(pin.entryChecksum())) {
                throw new ErisException.ChecksumMismatch(
                        entryName + " has hash " + actual + ", expected " + pin.entryChecksum());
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
